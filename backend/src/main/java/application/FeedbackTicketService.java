package application;

import domain.feedback.ImageHeader;
import infra.feedback.FilesystemScreenshotStore;
import repo.Db;
import repo.FeedbackTicketRepository;
import repo.FeedbackTicketRepository.Counter;
import repo.FeedbackTicketRepository.Image;
import repo.FeedbackTicketRepository.Message;
import repo.FeedbackTicketRepository.Ticket;

import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Feedback tickets (docs/DOMAIN_SPEC.md "Feedback tickets"): text only, strict ownership, server-side
 * limits. Owns the transactions; the author of a message is always chosen here from the entry point,
 * never from a request. Logs only ticket numbers, sizes and outcomes, never titles, texts or client info.
 */
public final class FeedbackTicketService {
    private static final Logger LOG = Logger.getLogger(FeedbackTicketService.class.getName());

    public enum Kind { BUG, WRONG_ITEM_DATA, IDEA, OTHER }

    public enum Code { NOT_FOUND, INVALID_REQUEST, TICKET_CLOSED, TOO_MANY_OPEN_TICKETS, RATE_LIMITED, UNAVAILABLE,
        IMAGE_TYPE_REJECTED, IMAGE_DIMENSIONS_REJECTED, IMAGE_TOO_LARGE, TOO_MANY_IMAGES, IMAGE_WINDOW_CLOSED,
        NOT_MESSAGE_AUTHOR, IMAGE_NOT_FOUND, STORAGE_FULL }

    /** A refused request; {@code retryAfterSeconds} is set only for {@link Code#RATE_LIMITED}. */
    public static final class Failure extends RuntimeException {
        private final Code code;
        private final long retryAfterSeconds;

        public Failure(Code code, String message) { this(code, message, 0); }

        Failure(Code code, String message, long retryAfterSeconds) {
            super(message);
            this.code = code;
            this.retryAfterSeconds = retryAfterSeconds;
        }

        public Code code() { return code; }
        public long retryAfterSeconds() { return retryAfterSeconds; }
    }

    /** The ticket's messages and, per message id, its images. */
    public record Detail(Ticket ticket, List<Message> messages, Map<UUID, List<Image>> images) {
        public Detail(Ticket ticket, List<Message> messages) { this(ticket, messages, Map.of()); }
    }

    /** A screenshot to send: the server's own media type and the stored bytes. */
    public record Screenshot(String mediaType, String extension, byte[] bytes) {}

    static final int TITLE_MAX = 80;
    static final int TEXT_MAX = 4000;
    static final int CLIENT_INFO_MAX = 300;
    static final int ACCOUNT_NAME_MAX = 100;
    static final int MAX_RAW_CHARS = 4 * TEXT_MAX;
    static final Duration POST_INTERVAL = Duration.ofSeconds(30);
    static final int POSTS_PER_ACCOUNT_PER_DAY = 10;
    static final int POSTS_PER_DAY_IN_TOTAL = 200;
    static final int OPEN_TICKETS_PER_ACCOUNT = 5;
    static final Duration RETENTION = Duration.ofDays(90);
    public static final int MAX_IMAGE_BYTES = 5 * 1024 * 1024;
    static final int IMAGES_PER_MESSAGE = 3;
    static final int IMAGES_PER_ACCOUNT_PER_DAY = 30;
    static final Duration IMAGE_WINDOW = Duration.ofMinutes(10);
    static final Duration ORPHAN_MIN_AGE = Duration.ofHours(1);
    private static final String IMAGES_REMOVED = "IMAGES_REMOVED";
    private static final String GLOBAL = "GLOBAL";

    @FunctionalInterface
    private interface Work<T> {
        T run(Connection con) throws SQLException;
    }

    private final Clock clock;
    private final FilesystemScreenshotStore store;
    private final long storageCapBytes;
    private final FeedbackTicketRepository repository = new FeedbackTicketRepository();

    public FeedbackTicketService(Clock clock, FilesystemScreenshotStore store, long storageCapBytes) {
        this.clock = clock;
        this.store = store;
        this.storageCapBytes = storageCapBytes;
    }

    // ---- player side ----

    public List<Ticket> list(UUID accountId) {
        return inTransaction(con -> repository.listOwned(con, accountId));
    }

    public Detail read(UUID accountId, UUID id) {
        return inTransaction(con -> {
            Ticket ticket = repository.findOwned(con, id, accountId).orElseThrow(FeedbackTicketService::notFound);
            if ("DELETED".equals(ticket.status())) return new Detail(ticket, List.of());
            List<Message> messages = repository.messages(con, id);
            markRead(con, id, false, messages);
            return new Detail(ticket, messages, imagesByMessage(con, id));
        });
    }

    public int unread(UUID accountId) {
        return inTransaction(con -> repository.unreadForUser(con, accountId));
    }

    /** @param accountName the verified session's name; stored only when {@code replyInGame} */
    public Detail create(UUID accountId, String accountName, Kind kind, String title, String text,
                         boolean replyInGame, boolean consent, String clientInfo) {
        if (!consent) throw invalid("Consent is required");
        if (kind == null) throw invalid("A kind is required");
        String cleanTitle = requireText(title, TITLE_MAX, false, "title");
        String cleanText = requireText(text, TEXT_MAX, true, "text");
        String info = optional(clientInfo, CLIENT_INFO_MAX);
        String name = replyInGame ? optional(accountName, ACCOUNT_NAME_MAX) : null;
        Detail created = inTransaction(con -> {
            Instant now = clock.instant();
            Posting posting = lockPosting(con, accountId, now);
            if (repository.countOpen(con, accountId) >= OPEN_TICKETS_PER_ACCOUNT) {
                throw new Failure(Code.TOO_MANY_OPEN_TICKETS, "Too many open tickets; close or delete one first");
            }
            admit(con, posting);
            UUID id = UUID.randomUUID();
            repository.insertTicket(con, id, accountId, kind.name(), cleanTitle, replyInGame, name, info, now);
            Message first = repository.insertMessage(con, id, "USER", cleanText, null, now);
            Ticket ticket = repository.findOwned(con, id, accountId).orElseThrow();
            return new Detail(ticket, List.of(first));
        });
        LOG.info(() -> "feedback ticket created number=" + created.ticket().number() + " titleChars="
                + FeedbackText.length(cleanTitle) + " textChars=" + FeedbackText.length(cleanText));
        return created;
    }

    public Message reply(UUID accountId, UUID id, String text) {
        String clean = requireText(text, TEXT_MAX, true, "text");
        Message message = inTransaction(con -> {
            Instant now = clock.instant();
            Posting posting = lockPosting(con, accountId, now);
            Ticket ticket = lockTicket(con, id, accountId);
            requireOpen(ticket);
            admit(con, posting);
            return repository.insertMessage(con, id, "USER", clean, null, now);
        });
        LOG.info(() -> "feedback user message stored textChars=" + FeedbackText.length(clean));
        return message;
    }

    /** Idempotent: a ticket that is already a tombstone stays unchanged. */
    public void delete(UUID accountId, UUID id) {
        removeFiles(inTransaction(con -> {
            lockTicket(con, id, accountId);
            return repository.tombstone(con, id, "USER", clock.instant(), false);
        }));
        LOG.info("feedback ticket deleted by=USER");
    }

    // ---- operator side (never limited) ----

    /** @param status {@code open}, {@code closed}, {@code deleted} or {@code all} (case-insensitive) */
    public List<Ticket> operatorList(String status) {
        String filter = switch (status == null ? "all" : status.toLowerCase(Locale.ROOT)) {
            case "open" -> "OPEN";
            case "closed" -> "CLOSED";
            case "deleted" -> "DELETED";
            case "all" -> null;
            default -> throw invalid("Unknown status filter");
        };
        return inTransaction(con -> repository.listForOperator(con, filter));
    }

    public Detail operatorRead(UUID id) {
        return inTransaction(con -> {
            Ticket ticket = repository.findForOperator(con, id).orElseThrow(FeedbackTicketService::notFound);
            if ("DELETED".equals(ticket.status())) {
                repository.markRead(con, id, true, ticket.lastMessageAt());
                return new Detail(ticket, List.of());
            }
            List<Message> messages = repository.messages(con, id);
            markRead(con, id, true, messages);
            return new Detail(ticket, messages, imagesByMessage(con, id));
        });
    }

    public int operatorUnread() {
        return inTransaction(con -> repository.unreadForOperator(con));
    }

    public Message operatorReply(UUID id, String text) {
        String clean = requireText(text, TEXT_MAX, true, "text");
        Message message = inTransaction(con -> {
            Ticket ticket = lockTicket(con, id, null);
            if ("DELETED".equals(ticket.status())) throw closed();
            return repository.insertMessage(con, id, "OPERATOR", clean, null, clock.instant());
        });
        LOG.info(() -> "feedback operator message stored textChars=" + FeedbackText.length(clean));
        return message;
    }

    public void close(UUID id) { changeStatus(id, "CLOSED"); }

    public void reopen(UUID id) { changeStatus(id, "OPEN"); }

    public void operatorDelete(UUID id) {
        removeFiles(inTransaction(con -> {
            lockTicket(con, id, null);
            return repository.tombstone(con, id, "OPERATOR", clock.instant(), true);
        }));
        LOG.info("feedback ticket deleted by=OPERATOR");
    }

    // ---- retention ----

    /** Removes tickets idle for 90 days (tombstones included) and counter rows from before today. */
    public void purgeExpired() {
        Instant now = clock.instant();
        List<Image> images = new java.util.ArrayList<>();
        int[] removed = inTransaction(con -> {
            images.addAll(repository.imagesOlderThan(con, now.minus(RETENTION)));
            return new int[] {
                    repository.purgeOlderThan(con, now.minus(RETENTION)),
                    repository.purgeCountersBefore(con, today(now), now.minus(POST_INTERVAL))};
        });
        removeFiles(images);
        LOG.info(() -> "feedback retention removedTickets=" + removed[0] + " removedCounterRows=" + removed[1]);
    }

    // ---- screenshots ----

    /**
     * Attaches a screenshot to a message of a ticket. {@code accountId} is the player's account, or null
     * for the operator, who may only attach to an operator message and is not limited per day. The type
     * and size come from the bytes; the file is written, then the row, and a failed row removes the file.
     */
    public UUID attachImage(UUID accountId, UUID ticketId, UUID messageId, byte[] bytes) {
        if (bytes == null || bytes.length == 0) throw invalid("An image file is required");
        if (bytes.length > MAX_IMAGE_BYTES) throw new Failure(Code.IMAGE_TOO_LARGE, "The image is larger than 5 MB");
        ImageHeader header = ImageHeader.parse(bytes)
                .orElseThrow(() -> new Failure(Code.IMAGE_TYPE_REJECTED, "Only PNG, JPEG and WebP images are accepted"));
        if (!header.dimensionsAllowed()) {
            throw new Failure(Code.IMAGE_DIMENSIONS_REJECTED, "The image is larger than 5120 px or 16 megapixels");
        }
        UUID imageId = UUID.randomUUID();
        boolean[] written = {false};
        try {
            inTransaction(con -> {
                Instant now = clock.instant();
                Counter mine = accountId == null ? null : repository.lockCounter(con, accountId.toString(), today(now));
                Ticket ticket = lockTicket(con, ticketId, accountId);
                requireOpen(ticket);
                Message message = repository.findMessage(con, ticketId, messageId).orElseThrow(FeedbackTicketService::notFound);
                if (!(accountId == null ? "OPERATOR" : "USER").equals(message.author())) {
                    throw new Failure(Code.NOT_MESSAGE_AUTHOR, "Only the author of a message can attach images to it");
                }
                if (now.isAfter(message.createdAt().plus(IMAGE_WINDOW))) {
                    throw new Failure(Code.IMAGE_WINDOW_CLOSED, "Images can only be added within 10 minutes of the message");
                }
                if (repository.countImages(con, messageId) >= IMAGES_PER_MESSAGE) {
                    throw new Failure(Code.TOO_MANY_IMAGES, "A message can have at most 3 images");
                }
                if (repository.totalImageBytes(con) + bytes.length > storageCapBytes) {
                    throw new Failure(Code.STORAGE_FULL, "The screenshot storage is full");
                }
                if (mine != null) {
                    if (mine.images() >= IMAGES_PER_ACCOUNT_PER_DAY) throw limited(untilNextDay(now));
                    repository.recordImage(con, accountId.toString(), today(now));
                }
                written[0] = true;
                try {
                    store.write(imageId, header.extension(), bytes);
                } catch (IOException unwritable) {
                    LOG.warning("feedback image not written id=" + imageId);
                    throw new Failure(Code.UNAVAILABLE, "Feedback is not available right now");
                }
                repository.insertImage(con, new Image(imageId, messageId, header.mediaType(), bytes.length,
                        header.width(), header.height()), now);
                return null;
            });
        } catch (RuntimeException failure) {
            if (written[0]) removeFiles(List.of(new Image(imageId, messageId, header.mediaType(), 0, 0, 0)));
            LOG.info(() -> "feedback image refused id=" + imageId + " size=" + bytes.length + " outcome="
                    + (failure instanceof Failure f ? f.code() : "ERROR"));
            throw failure;
        }
        LOG.info(() -> "feedback image stored id=" + imageId + " size=" + bytes.length + " outcome=STORED");
        return imageId;
    }

    /** The image for its owner ({@code accountId}) or, with null, for the operator. */
    public Screenshot image(UUID accountId, UUID imageId) {
        Image image = inTransaction(con -> accountId == null ? repository.findImage(con, imageId)
                : repository.findImage(con, imageId, accountId)).orElseThrow(FeedbackTicketService::imageNotFound);
        String extension = extensionOf(image);
        byte[] bytes;
        try {
            bytes = store.read(image.id(), extension);
        } catch (IOException unreadable) {
            LOG.warning("feedback image unreadable id=" + image.id());
            throw new Failure(Code.UNAVAILABLE, "Feedback is not available right now");
        }
        if (bytes == null) throw imageNotFound();
        return new Screenshot(image.mediaType(), extension, bytes);
    }

    /** Removes one image and tells the player in the ticket. */
    public void removeImage(UUID imageId) {
        UUID ticketId = inTransaction(con -> repository.ticketOfImage(con, imageId)).orElseThrow(FeedbackTicketService::imageNotFound);
        removeImages(ticketId, imageId);
    }

    /** Removes every image of a ticket and tells the player in the ticket (nothing to remove: nothing added). */
    public void removeAllImages(UUID ticketId) { removeImages(ticketId, null); }

    private void removeImages(UUID ticketId, UUID onlyImage) {
        List<Image> removed = new java.util.ArrayList<>();
        inTransaction(con -> {
            lockTicket(con, ticketId, null);
            for (Image image : repository.imagesOfTicket(con, ticketId)) {
                if (onlyImage == null || onlyImage.equals(image.id())) removed.add(image);
            }
            if (removed.isEmpty()) return null;
            for (Image image : removed) repository.deleteImage(con, image.id());
            repository.insertMessage(con, ticketId, "SYSTEM", Integer.toString(removed.size()), IMAGES_REMOVED,
                    clock.instant());
            return null;
        });
        if (onlyImage != null && removed.isEmpty()) throw imageNotFound();
        removeFiles(removed);
        LOG.info(() -> "feedback images removed by=OPERATOR count=" + removed.size());
    }

    /** Deletes the files of rows that are already gone; a failure is logged and left to the orphan check. */
    public void removeFiles(List<Image> images) {
        for (Image image : images) {
            try {
                store.delete(image.id(), extensionOf(image));
            } catch (IOException | RuntimeException failure) {
                LOG.warning("feedback image file not removed id=" + image.id());
            }
        }
    }

    /** Removes files without a row (after a crash) and stray temporary files, once they are an hour old. */
    public void removeOrphanFiles() {
        Set<UUID> known = inTransaction(repository::allImageIds);
        Instant cutoff = clock.instant().minus(ORPHAN_MIN_AGE);
        int removed = 0;
        try {
            for (FilesystemScreenshotStore.Entry entry : store.list()) {
                if (entry.modified().isAfter(cutoff) || known.contains(idOf(entry.name()))) continue;
                store.deleteByName(entry.name());
                removed++;
            }
        } catch (IOException failure) {
            LOG.warning("feedback orphan check failed");
        }
        int count = removed;
        LOG.info(() -> "feedback orphan check removedFiles=" + count);
    }

    /** The UUID a file name starts with; a stray temporary file or foreign name has none (null). */
    private static UUID idOf(String name) {
        if (name.endsWith(".tmp")) return null;
        try {
            return UUID.fromString(name.substring(0, name.indexOf('.')));
        } catch (RuntimeException notOurs) {
            return null;
        }
    }

    private static String extensionOf(Image image) {
        return ImageHeader.extensionOf(image.mediaType());
    }

    private Map<UUID, List<Image>> imagesByMessage(Connection con, UUID ticketId) throws SQLException {
        Map<UUID, List<Image>> byMessage = new HashMap<>();
        for (Image image : repository.imagesOfTicket(con, ticketId)) {
            byMessage.computeIfAbsent(image.messageId(), k -> new java.util.ArrayList<>()).add(image);
        }
        return byMessage;
    }

    // ---- internals ----

    /** Marks read only up to the newest message in the response; a later reply stays unread. */
    private void markRead(Connection con, UUID id, boolean operatorSide, List<Message> shown) throws SQLException {
        if (shown.isEmpty()) return;
        repository.markRead(con, id, operatorSide, shown.get(shown.size() - 1).createdAt());
    }

    private Ticket lockTicket(Connection con, UUID id, UUID accountId) throws SQLException {
        return repository.lockTicket(con, id, accountId).orElseThrow(FeedbackTicketService::notFound);
    }

    private void changeStatus(UUID id, String status) {
        inTransaction(con -> {
            Ticket ticket = lockTicket(con, id, null);
            if ("DELETED".equals(ticket.status())) throw closed();
            repository.setStatus(con, id, status);
            return null;
        });
    }

    /** The locked counters of one post; the account row is always locked before GLOBAL. */
    private record Posting(UUID accountId, LocalDate day, Instant now, Counter mine, Counter global) {}

    private Posting lockPosting(Connection con, UUID accountId, Instant now) throws SQLException {
        LocalDate day = today(now);
        Counter mine = repository.lockCounter(con, accountId.toString(), day);
        Counter global = repository.lockCounter(con, GLOBAL, day);
        return new Posting(accountId, day, now, mine, global);
    }

    /** Applies the three limits, then counts the post; a thrown refusal rolls the counters back. */
    private void admit(Connection con, Posting p) throws SQLException {
        String key = p.accountId().toString();
        Instant last = repository.lastPostAt(con, key).orElse(null);
        if (last != null && p.now().isBefore(last.plus(POST_INTERVAL))) {
            throw limited(Duration.between(p.now(), last.plus(POST_INTERVAL)));
        }
        boolean full = p.mine().posts() >= POSTS_PER_ACCOUNT_PER_DAY || p.global().posts() >= POSTS_PER_DAY_IN_TOTAL;
        if (full) throw limited(untilNextDay(p.now()));
        repository.recordPost(con, key, p.day(), p.now());
        repository.recordPost(con, GLOBAL, p.day(), p.now());
    }

    private static Duration untilNextDay(Instant now) {
        return Duration.between(now, today(now).plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant());
    }

    private static Failure imageNotFound() { return new Failure(Code.IMAGE_NOT_FOUND, "No such image"); }

    private static Failure limited(Duration wait) {
        long seconds = Math.max(1, (wait.toMillis() + 999) / 1000);
        return new Failure(Code.RATE_LIMITED, "Too many posts; try again later", seconds);
    }

    private static LocalDate today(Instant now) { return LocalDate.ofInstant(now, ZoneOffset.UTC); }

    private static void requireOpen(Ticket ticket) {
        if (!"OPEN".equals(ticket.status())) throw closed();
    }

    private static Failure closed() { return new Failure(Code.TICKET_CLOSED, "This ticket is closed"); }

    private static Failure notFound() { return new Failure(Code.NOT_FOUND, "No such ticket"); }

    private static Failure invalid(String message) { return new Failure(Code.INVALID_REQUEST, message); }

    private static String requireText(String raw, int max, boolean keepNewlines, String field) {
        if (raw != null && raw.length() > MAX_RAW_CHARS) throw invalid("The " + field + " is too long");
        String clean = FeedbackText.clean(raw, keepNewlines);
        int length = FeedbackText.length(clean);
        if (length < 1 || length > max) throw invalid("The " + field + " must be 1 to " + max + " characters");
        return clean;
    }

    /** Single-line optional text, cut to {@code max}; null when nothing is left. */
    private static String optional(String raw, int max) {
        if (raw == null) return null;
        String clean = FeedbackText.truncate(FeedbackText.clean(raw.length() > MAX_RAW_CHARS
                ? raw.substring(0, MAX_RAW_CHARS) : raw, false), max);
        return clean.isEmpty() ? null : clean;
    }

    private <T> T inTransaction(Work<T> work) {
        try (Connection con = Db.open()) {
            con.setAutoCommit(false);
            try {
                T result = work.run(con);
                con.commit();
                return result;
            } catch (SQLException | RuntimeException failure) {
                try { con.rollback(); } catch (SQLException suppressed) { failure.addSuppressed(suppressed); }
                throw failure;
            }
        } catch (SQLException unavailable) {
            LOG.log(Level.WARNING, "feedback store unavailable sqlState=" + unavailable.getSQLState());
            throw new Failure(Code.UNAVAILABLE, "Feedback is not available right now");
        }
    }
}
