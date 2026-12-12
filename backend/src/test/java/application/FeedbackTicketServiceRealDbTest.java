package application;

import application.FeedbackTicketService.Code;
import application.FeedbackTicketService.Failure;
import application.FeedbackTicketService.Kind;
import application.access.AccountAccessService;
import application.access.AccountSessions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import model.AccountScope;
import repo.FeedbackTicketRepository.Ticket;
import support.FeedbackTestSchema;
import sync.AccountRefreshGateway;
import web.BackgroundTaskServiceTasks;
import web.task.BackgroundTaskService;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Real PostgreSQL in a disposable schema: lifecycle, read markers, limits, text, retention, deletion. */
class FeedbackTicketServiceRealDbTest {
    private static final UUID A = UUID.fromString("10000000-0000-0000-0000-00000000000a");
    private static final UUID B = UUID.fromString("20000000-0000-0000-0000-00000000000b");
    private static final Instant START = Instant.parse("2026-12-12T10:00:00Z");

    private final AtomicReference<Instant> now = new AtomicReference<>(START);
    private final Clock clock = new Clock() {
        public ZoneOffset getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return this; }
        public Instant instant() { return now.get(); }
    };
    private FeedbackTestSchema db;
    private FeedbackTicketService service;

    @BeforeEach
    void setUp() throws Exception {
        db = new FeedbackTestSchema();
        service = new FeedbackTicketService(clock, new infra.feedback.FilesystemScreenshotStore(java.nio.file.Path.of(System.getProperty("java.io.tmpdir"), "fb-" + UUID.randomUUID())), 1L << 30);
    }

    @AfterEach
    void tearDown() throws Exception { db.close(); }

    private static String cp(int codePoint) { return new String(Character.toChars(codePoint)); }

    private void later(Duration d) { now.set(now.get().plus(d)); }

    private FeedbackTicketService.Detail create(UUID account, String title, String text) {
        return service.create(account, "Name.1234", Kind.BUG, title, text, false, true, "Firefox 130");
    }

    private Code codeOf(Runnable action) {
        return assertThrows(Failure.class, action::run).code();
    }

    @Test
    void ticketLifecycleCreateListReadReplyCloseReopenDelete() throws Exception {
        var created = create(A, "Wrong price", "The price is wrong");
        UUID id = created.ticket().id();
        assertEquals("OPEN", created.ticket().status());
        assertEquals(1, created.ticket().number());
        assertEquals(1, created.messages().size());
        assertEquals("USER", created.messages().get(0).author());

        later(Duration.ofMinutes(1));
        service.reply(A, id, "More detail");
        later(Duration.ofMinutes(1));
        assertEquals(List.of(id), service.list(A).stream().map(Ticket::id).toList());
        assertEquals(2, service.read(A, id).messages().size());

        service.close(id);
        assertEquals("CLOSED", service.read(A, id).ticket().status());
        assertEquals(Code.TICKET_CLOSED, codeOf(() -> service.reply(A, id, "late")));
        service.reopen(id);
        later(Duration.ofMinutes(1));
        service.reply(A, id, "works again");

        service.delete(A, id);
        var tombstone = service.read(A, id);
        assertEquals("DELETED", tombstone.ticket().status());
        assertEquals("USER", tombstone.ticket().deletedBy());
        assertEquals("", tombstone.ticket().title());
        assertNull(tombstone.ticket().clientInfo());
        assertTrue(tombstone.messages().isEmpty());
        assertEquals(0, db.count("SELECT count(*) FROM feedback_message"));
        service.delete(A, id); // deleting a tombstone again changes nothing
        assertEquals(Code.TICKET_CLOSED, codeOf(() -> service.reply(A, id, "after delete")));
    }

    @Test
    void readMarkersAndUnreadCountsOnBothSides() {
        UUID id = create(A, "Idea", "Please add X").ticket().id();
        assertEquals(1, service.operatorUnread());
        assertEquals(0, service.unread(A));

        service.operatorRead(id);
        assertEquals(0, service.operatorUnread());

        later(Duration.ofMinutes(1));
        service.operatorReply(id, "Thanks");
        assertEquals(1, service.unread(A));
        assertTrue(service.list(A).get(0).unread());
        assertEquals(0, service.operatorUnread(), "an operator message is not unread for the operator");

        service.read(A, id);
        assertEquals(0, service.unread(A));
        assertFalse(service.list(A).get(0).unread());

        later(Duration.ofMinutes(1));
        service.reply(A, id, "More");
        assertEquals(1, service.operatorUnread());
        assertTrue(service.operatorList("open").get(0).unread());
        service.operatorRead(id);
        assertEquals(0, service.operatorUnread());
    }

    @Test
    void readMarkerCoversOnlyTheMessagesReturnedNotTheClock() throws Exception {
        UUID id = create(A, "Idea", "Please add X").ticket().id();
        later(Duration.ofMinutes(1));
        service.operatorReply(id, "Thanks");
        later(Duration.ofMinutes(5));
        service.read(A, id);
        // A reply stamped before the read's clock but committed after it was never shown.
        try (var con = repo.Db.open()) {
            new repo.FeedbackTicketRepository().insertMessage(con, id, "OPERATOR", "Late", null,
                    clock.instant().minus(Duration.ofMinutes(2)));
        }
        assertEquals(1, service.unread(A));
    }

    @Test
    void anOlderOverlappingReadNeverMovesTheReadMarkerBack() throws Exception {
        UUID id = create(A, "Idea", "Please add X").ticket().id();
        var repository = new repo.FeedbackTicketRepository();
        Instant older = START.plus(Duration.ofMinutes(1));
        Instant newer = START.plus(Duration.ofMinutes(2));
        try (var con = repo.Db.open()) {
            for (boolean operatorSide : new boolean[] {false, true}) {
                repository.markRead(con, id, operatorSide, newer);
                repository.markRead(con, id, operatorSide, older);
            }
        }
        String expected = java.sql.Timestamp.from(newer).toString();
        assertEquals(1, db.count("SELECT count(*) FROM feedback_ticket WHERE user_read_at = '" + expected
                + "' AND operator_read_at = '" + expected + "'"));
    }

    @Test
    void accountTombstoneAndConcurrentOperatorReplyAreSerialized() throws Exception {
        UUID id = create(A, "Bug", "Text").ticket().id();
        var repository = new repo.FeedbackTicketRepository();
        java.util.concurrent.CompletableFuture<Code> reply;
        try (var con = repo.Db.open()) {
            con.setAutoCommit(false);
            repository.tombstoneAccount(con, A, clock.instant());
            // The lock is held before the reply starts, so the reply cannot win the race.
            reply = java.util.concurrent.CompletableFuture.supplyAsync(() -> codeOf(() -> service.operatorReply(id, "Late")));
            Thread.sleep(300);
            assertFalse(reply.isDone() && db.count("SELECT count(*) FROM feedback_message") > 0);
            con.commit();
        }
        assertEquals(0, db.count("SELECT count(*) FROM feedback_message"));
        assertEquals(Code.TICKET_CLOSED, reply.get(10, java.util.concurrent.TimeUnit.SECONDS));
    }

    @Test
    void tombstonesAreUnseenUntilTheOperatorReadsThem() throws Exception {
        UUID id = create(A, "Secret title", "Secret text").ticket().id();
        service.operatorRead(id);
        later(Duration.ofMinutes(1));
        service.delete(A, id);
        assertEquals(1, service.operatorUnread());
        var summary = service.operatorList("deleted").get(0);
        assertEquals("", summary.title());
        assertTrue(summary.unread());
        service.operatorRead(id);
        assertEquals(0, service.operatorUnread());

        UUID second = create(B, "Other", "Text").ticket().id();
        later(Duration.ofMinutes(1));
        service.operatorDelete(second);
        assertEquals("OPERATOR", service.operatorRead(second).ticket().deletedBy());
        assertEquals(0, service.operatorUnread(), "the deleting operator has seen their own tombstone");
        assertEquals(Code.TICKET_CLOSED, codeOf(() -> service.operatorReply(second, "x")));
        assertEquals(Code.TICKET_CLOSED, codeOf(() -> service.close(second)));
    }

    @Test
    void anotherAccountsTicketIsNotFoundForReadReplyAndDelete() {
        UUID id = create(A, "Mine", "Text").ticket().id();
        assertEquals(Code.NOT_FOUND, codeOf(() -> service.read(B, id)));
        assertEquals(Code.NOT_FOUND, codeOf(() -> service.reply(B, id, "hi")));
        assertEquals(Code.NOT_FOUND, codeOf(() -> service.delete(B, id)));
        assertEquals(Code.NOT_FOUND, codeOf(() -> service.read(A, UUID.randomUUID())));
        assertTrue(service.list(B).isEmpty());
        assertEquals("OPEN", service.read(A, id).ticket().status());
    }

    @Test
    void accountNameIsStoredOnlyWithReplyInGame() throws Exception {
        service.create(A, "Name.1234", Kind.IDEA, "With", "Text", true, true, null);
        later(Duration.ofMinutes(1));
        service.create(A, "Name.1234", Kind.IDEA, "Without", "Text", false, true, null);
        assertEquals("Name.1234", db.text("SELECT account_name FROM feedback_ticket WHERE title = 'With'"));
        assertNull(db.text("SELECT account_name FROM feedback_ticket WHERE title = 'Without'"));
    }

    @Test
    void secondPostWithinThirtySecondsIsRateLimitedWithRetryAfter() {
        UUID id = create(A, "One", "Text").ticket().id();
        later(Duration.ofSeconds(10));
        var failure = assertThrows(Failure.class, () -> service.reply(A, id, "too fast"));
        assertEquals(Code.RATE_LIMITED, failure.code());
        assertEquals(20, failure.retryAfterSeconds());
        later(Duration.ofSeconds(20));
        service.reply(A, id, "now fine");
        assertEquals(2, service.read(A, id).messages().size(), "the refused post stored nothing");
    }

    @Test
    void eleventhPostOfTheDayIsRefusedAndDeletingNeverLowersTheCounter() {
        UUID id = create(A, "Day", "Text").ticket().id();
        for (int i = 1; i < 10; i++) {
            later(Duration.ofMinutes(1));
            service.reply(A, id, "post " + i);
        }
        later(Duration.ofMinutes(1));
        service.delete(A, id);
        later(Duration.ofMinutes(1));
        var failure = assertThrows(Failure.class, () -> create(A, "Eleventh", "Text"));
        assertEquals(Code.RATE_LIMITED, failure.code());
        assertTrue(failure.retryAfterSeconds() > 0 && failure.retryAfterSeconds() <= 86_400);
        assertEquals(0, service.list(A).stream().filter(t -> "OPEN".equals(t.status())).count());
        now.set(Instant.parse("2026-12-13T00:00:00Z"));
        create(A, "Next day", "Text");
    }

    @Test
    void globalDailyCapRefusesEveryAccountUntilMidnight() throws Exception {
        db.exec("INSERT INTO feedback_post_counter(scope_key, utc_day, posts) VALUES ('GLOBAL', '2026-12-12', 200)");
        var failure = assertThrows(Failure.class, () -> create(A, "Capped", "Text"));
        assertEquals(Code.RATE_LIMITED, failure.code());
        assertEquals(14 * 3600, failure.retryAfterSeconds());
        assertEquals(0, db.count("SELECT count(*) FROM feedback_ticket"));
    }

    @Test
    void sixthOpenTicketIsConflictAndOperatorIsNotLimited() {
        for (int i = 0; i < 5; i++) {
            create(A, "T" + i, "Text");
            later(Duration.ofMinutes(1));
        }
        assertEquals(Code.TOO_MANY_OPEN_TICKETS, codeOf(() -> create(A, "Sixth", "Text")));
        UUID id = service.list(A).get(0).id();
        for (int i = 0; i < 12; i++) service.operatorReply(id, "reply " + i); // no gap, more than 10 posts
        service.close(id);
        create(A, "After close", "Text");
    }

    @Test
    void textIsStoredByteIdenticalAndCleanedOfControlAndBidiCharacters() {
        String script = "<script>alert(1)</script>";
        String img = "<img src=x onerror=alert(1)>";
        var created = service.create(A, "n", Kind.OTHER, script, img, false, true, "<b>ua</b>");
        assertEquals(script, service.read(A, created.ticket().id()).ticket().title());
        assertEquals(img, service.read(A, created.ticket().id()).messages().get(0).text());

        later(Duration.ofMinutes(1));
        // Built from code points: a literal \u202E would be seen by the compiler as the character itself.
        String dirty = "  a" + cp(0) + "b" + cp(7) + "c\td" + cp(0x202E) + "e" + cp(0x2066) + "f" + cp(0x200B) + "g"
                + cp(0x200D) + "h" + cp(0xFEFF) + "i\r\nj" + cp(0x85) + "k  ";
        var cleaned = service.create(A, "n", Kind.OTHER, "T" + cp(0x202E) + "\nitle", dirty, false, true, null);
        assertEquals("T itle", cleaned.ticket().title());
        assertEquals("abcdefghi\njk", cleaned.messages().get(0).text());
    }

    @Test
    void invalidInputIsRejectedBeforeAnythingIsStored() throws Exception {
        assertEquals(Code.INVALID_REQUEST, codeOf(() -> service.create(A, null, Kind.BUG, "t", "x".repeat(4001), false, true, null)));
        assertEquals(Code.INVALID_REQUEST, codeOf(() -> service.create(A, null, Kind.BUG, "t", "  ​ ", false, true, null)));
        assertEquals(Code.INVALID_REQUEST, codeOf(() -> service.create(A, null, Kind.BUG, "t", "ok", false, false, null)));
        assertEquals(Code.INVALID_REQUEST, codeOf(() -> service.create(A, null, Kind.BUG, "x".repeat(81), "ok", false, true, null)));
        assertEquals(Code.INVALID_REQUEST, codeOf(() -> service.create(A, null, null, "t", "ok", false, true, null)));
        assertEquals(Code.INVALID_REQUEST, codeOf(() -> service.operatorList("bogus")));
        service.create(A, null, Kind.BUG, "x".repeat(80), "y".repeat(4000), false, true, "c".repeat(900));
        assertEquals(1, db.count("SELECT count(*) FROM feedback_ticket"), "only the valid request was stored");
        assertEquals(300, db.count("SELECT char_length(client_info) FROM feedback_ticket"));
    }

    @Test
    void counterPurgeKeepsTheCooldownAcrossUtcMidnight() throws Exception {
        now.set(Instant.parse("2026-12-12T23:59:55Z"));
        create(A, "First", "Text");
        now.set(Instant.parse("2026-12-13T00:00:05Z"));
        service.purgeExpired();
        now.set(Instant.parse("2026-12-13T00:00:06Z"));
        var failure = assertThrows(Failure.class, () -> create(A, "Second", "Text"));
        assertEquals(Code.RATE_LIMITED, failure.code());
    }

    @Test
    void retentionRemovesTicketsOlderThanNinetyDaysAndKeepsYoungerOnes() throws Exception {
        UUID old = create(A, "Old", "Text").ticket().id();
        later(Duration.ofMinutes(1));
        UUID young = create(B, "Young", "Text").ticket().id();
        later(Duration.ofMinutes(1));
        UUID oldTombstone = create(A, "Old gone", "Text").ticket().id();
        service.delete(A, oldTombstone);
        db.exec("UPDATE feedback_ticket SET last_message_at = '2026-09-01T00:00:00Z' WHERE id IN ('" + old + "','" + oldTombstone + "')");
        db.exec("UPDATE feedback_ticket SET last_message_at = '2026-09-20T00:00:00Z' WHERE id = '" + young + "'");
        db.exec("INSERT INTO feedback_post_counter(scope_key, utc_day, posts) VALUES ('x', '2026-12-01', 3)");
        now.set(Instant.parse("2026-12-12T10:00:00Z")); // 2026-09-01 is 102 days back, 2026-09-20 is 83
        service.purgeExpired();
        assertEquals(1, db.count("SELECT count(*) FROM feedback_ticket"));
        assertEquals(young.toString(), db.text("SELECT id::text FROM feedback_ticket"));
        assertEquals(1, db.count("SELECT count(*) FROM feedback_message"), "messages of removed tickets go with them");
        assertEquals(0, db.count("SELECT count(*) FROM feedback_post_counter WHERE scope_key = 'x'"));
    }

    @Test
    void deleteCachedDataLeavesAccountDataTombstonesAndNoMessages() throws Exception {
        db.exec("INSERT INTO account_registry(account_id) VALUES ('" + A + "')");
        UUID open = service.create(A, "Name.1234", Kind.BUG, "Title", "Secret", true, true, "UA").ticket().id();
        later(Duration.ofMinutes(1));
        UUID userDeleted = create(A, "Gone", "Text").ticket().id();
        service.delete(A, userDeleted);
        UUID other = create(B, "Other", "Text").ticket().id();

        try (var tasks = new BackgroundTaskService()) {
            var access = new AccountAccessService(key -> { throw new IllegalStateException(); },
                    new AccountSessions(clock, 4));
            var coordinator = new ScopedAccountRefreshCoordinator(new AccountRefreshService(new AccountRefreshGateway() {}),
                    new BackgroundTaskServiceTasks(tasks), access, key -> url -> null);
            assertEquals(AccountDataDeletionService.Result.DELETED,
                    new AccountDataDeletionService(access, coordinator).delete(AccountScope.of(A), 0));
        }

        assertEquals("DELETED", db.text("SELECT status FROM feedback_ticket WHERE id = '" + open + "'"));
        assertEquals("ACCOUNT_DATA", db.text("SELECT deleted_by FROM feedback_ticket WHERE id = '" + open + "'"));
        assertEquals("USER", db.text("SELECT deleted_by FROM feedback_ticket WHERE id = '" + userDeleted + "'"));
        assertEquals(0, db.count("SELECT count(*) FROM feedback_ticket WHERE account_id IS NOT NULL AND id <> '" + other + "'"));
        assertEquals("", db.text("SELECT title FROM feedback_ticket WHERE id = '" + open + "'"));
        assertNull(db.text("SELECT account_name FROM feedback_ticket WHERE id = '" + open + "'"));
        assertNull(db.text("SELECT client_info FROM feedback_ticket WHERE id = '" + open + "'"));
        assertEquals(1, db.count("SELECT count(*) FROM feedback_message"), "only the other account keeps a message");
        assertEquals(0, db.count("SELECT count(*) FROM feedback_post_counter WHERE scope_key = '" + A + "'"));
        var seen = service.operatorList("deleted");
        assertEquals(2, seen.size());
        assertTrue(seen.stream().allMatch(t -> t.title().isEmpty()));
        assertEquals("OPEN", service.operatorRead(other).ticket().status());
    }

    @Test
    void aLogLineWrittenWhileATicketIsCreatedHoldsNoTitleOrText() {
        var lines = new java.util.ArrayList<String>();
        Handler capture = new Handler() {
            @Override public void publish(LogRecord record) { lines.add(new java.util.logging.SimpleFormatter().format(record)); }
            @Override public void flush() {}
            @Override public void close() {}
        };
        Logger root = Logger.getLogger("");
        root.addHandler(capture);
        try {
            service.create(A, "Name.1234", Kind.BUG, "UniqueTitleMarker", "UniqueTextMarker", true, true, "UniqueClientMarker");
            service.operatorReply(service.list(A).get(0).id(), "UniqueReplyMarker");
        } finally {
            root.removeHandler(capture);
        }
        assertFalse(lines.isEmpty(), "creating a ticket logs its number and sizes");
        for (String line : lines) {
            for (String secret : List.of("UniqueTitleMarker", "UniqueTextMarker", "UniqueClientMarker", "UniqueReplyMarker", "Name.1234")) {
                assertFalse(line.contains(secret), line);
            }
        }
        assertTrue(lines.stream().anyMatch(l -> l.contains("number=1") && l.contains("textChars=")));
    }
}
