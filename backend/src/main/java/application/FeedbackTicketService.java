package application;

import repo.Db;
import repo.FeedbackTicketRepository;
import repo.FeedbackTicketRepository.Counter;
import repo.FeedbackTicketRepository.Message;
import repo.FeedbackTicketRepository.Ticket;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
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

    public enum Code { NOT_FOUND, INVALID_REQUEST, TICKET_CLOSED, TOO_MANY_OPEN_TICKETS, RATE_LIMITED, UNAVAILABLE }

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

    public record Detail(Ticket ticket, List<Message> messages) {}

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
    private static final String GLOBAL = "GLOBAL";

    @FunctionalInterface
    private interface Work<T> {
        T run(Connection con) throws SQLException;
    }

    private final Clock clock;
    private final FeedbackTicketRepository repository = new FeedbackTicketRepository();

    public FeedbackTicketService(Clock clock) { this.clock = clock; }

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
            return new Detail(ticket, messages);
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
        inTransaction(con -> {
            lockTicket(con, id, accountId);
            repository.tombstone(con, id, "USER", clock.instant(), false);
            return null;
        });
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
            return new Detail(ticket, messages);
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
        inTransaction(con -> {
            lockTicket(con, id, null);
            repository.tombstone(con, id, "OPERATOR", clock.instant(), true);
            return null;
        });
        LOG.info("feedback ticket deleted by=OPERATOR");
    }

    // ---- retention ----

    /** Removes tickets idle for 90 days (tombstones included) and counter rows from before today. */
    public void purgeExpired() {
        Instant now = clock.instant();
        int[] removed = inTransaction(con -> new int[] {
                repository.purgeOlderThan(con, now.minus(RETENTION)),
                repository.purgeCountersBefore(con, today(now), now.minus(POST_INTERVAL))});
        LOG.info(() -> "feedback retention removedTickets=" + removed[0] + " removedCounterRows=" + removed[1]);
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
        if (full) throw limited(Duration.between(p.now(), p.day().plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant()));
        repository.recordPost(con, key, p.day(), p.now());
        repository.recordPost(con, GLOBAL, p.day(), p.now());
    }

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
