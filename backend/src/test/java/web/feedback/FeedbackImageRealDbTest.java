package web.feedback;

import application.FeedbackTicketService;
import application.access.AccountAccessService;
import application.access.AccountContext;
import application.access.AccountSessions;
import application.access.OwnerPolicy;
import com.jayway.jsonpath.JsonPath;
import domain.access.AccountGrant;
import domain.access.AccountProof;
import domain.access.InvalidCredentialException;
import infra.feedback.FilesystemScreenshotStore;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import support.FeedbackImages;
import support.FeedbackTestSchema;
import web.access.AccountAccessHttp;
import web.access.OwnerAccess;
import web.access.RequestAccountContext;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Screenshot upload, download, deletion and cleanup over a real PostgreSQL schema and a temporary directory. */
class FeedbackImageRealDbTest {
    private static final String ORIGIN = "http://localhost";
    private static final UUID PLAYER = UUID.fromString("10000000-0000-0000-0000-00000000000a");
    private static final UUID OTHER = UUID.fromString("20000000-0000-0000-0000-00000000000b");
    private static final String OWNER = "aaaaaaaa-1111-2222-3333-444444444444";
    private static final String PLAYER_API = "/api/account/feedback";
    private static final String OPERATOR_API = "/api/system/feedback";

    @TempDir Path dir;

    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-12T10:00:00Z"));
    private final Clock clock = new Clock() {
        public ZoneOffset getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return this; }
        public Instant instant() { return now.get(); }
    };
    private FeedbackTestSchema db;
    private MockMvc mvc;
    private AccountSessions sessions;
    private FeedbackTicketService service;
    private FilesystemScreenshotStore store;

    @BeforeEach
    void setUp() throws Exception {
        db = new FeedbackTestSchema();
        sessions = new AccountSessions(Clock.systemUTC(), 8);
        store = new FilesystemScreenshotStore(dir);
        build(1L << 30);
    }

    private void build(long cap) {
        var access = new AccountAccessService(key -> { throw new InvalidCredentialException("no"); }, sessions);
        var http = new AccountAccessHttp("");
        service = new FeedbackTicketService(clock, store, cap);
        mvc = MockMvcBuilders.standaloneSetup(new FeedbackApiController(service, http),
                        new OwnerFeedbackApiController(service, new OwnerAccess(access, new OwnerPolicy(OWNER)), http))
                .addInterceptors(new org.springframework.web.servlet.HandlerInterceptor() {
                    // what AccountAccessInterceptor does on /api/account/**: the download must replace it
                    @Override
                    public boolean preHandle(jakarta.servlet.http.HttpServletRequest request,
                                             jakarta.servlet.http.HttpServletResponse response, Object handler) {
                        response.setHeader("Cache-Control", "no-store");
                        return true;
                    }
                })
                .setControllerAdvice(new FeedbackApiExceptionHandler()).build();
    }

    @AfterEach
    void tearDown() throws Exception { db.close(); }

    private <B extends AbstractMockHttpServletRequestBuilder<B>> B as(B b, UUID account) {
        return b.header("Origin", ORIGIN).requestAttr(RequestAccountContext.ATTRIBUTE, new AccountContext(
                account.toString(), Set.of(), Set.of(), "ctx", Instant.parse("2099-01-01T00:00:00Z"), "Player.1234"));
    }

    private <B extends AbstractMockHttpServletRequestBuilder<B>> B asOwner(B b) {
        var issued = sessions.establish(new AccountProof(OWNER, Set.of(AccountGrant.ACCOUNT), Set.of(), null));
        return b.header("Origin", ORIGIN).cookie(new Cookie(AccountAccessHttp.SESSION_COOKIE, issued.sessionId()))
                .header(AccountAccessHttp.ACCESS_CONTEXT_HEADER, issued.context().accessContext());
    }

    private static org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder upload(String url, String fileName, byte[] bytes) {
        return multipart(url).file(new MockMultipartFile("image", fileName, "image/png", bytes));
    }

    /** Creates a ticket and returns {ticketId, firstMessageId}. */
    private String[] ticket() throws Exception {
        now.set(now.get().plus(Duration.ofMinutes(1)));
        MvcResult r = mvc.perform(as(post(PLAYER_API + "/tickets"), PLAYER).contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"BUG\",\"title\":\"T\",\"text\":\"Text\",\"consent\":true}")).andReturn();
        String body = r.getResponse().getContentAsString();
        return new String[] {JsonPath.read(body, "$.id"), JsonPath.read(body, "$.messages[0].id")};
    }

    private String operatorMessage(String ticketId) throws Exception {
        MvcResult r = mvc.perform(asOwner(post(OPERATOR_API + "/tickets/" + ticketId + "/messages"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"Please send a screenshot\"}")).andReturn();
        return JsonPath.read(r.getResponse().getContentAsString(), "$.id");
    }

    private String playerUpload(String[] ticket, byte[] bytes) throws Exception {
        MvcResult r = mvc.perform(as(upload(PLAYER_API + "/tickets/" + ticket[0] + "/messages/" + ticket[1] + "/images",
                "shot.png", bytes), PLAYER)).andExpect(status().isCreated()).andReturn();
        return JsonPath.read(r.getResponse().getContentAsString(), "$.id");
    }

    private void expectPlayerUpload(String[] ticket, String message, byte[] bytes, int status, String code) throws Exception {
        mvc.perform(as(upload(PLAYER_API + "/tickets/" + ticket[0] + "/messages/" + message + "/images", "x.png", bytes), PLAYER))
                .andExpect(status().is(status)).andExpect(jsonPath("$.error").value(code));
    }

    private long files() throws Exception {
        try (Stream<Path> s = Files.list(dir)) { return s.count(); }
    }

    private static byte[] pngOfSize(long width, long height) {
        byte[] b = FeedbackImages.PNG.clone();
        for (int i = 0; i < 4; i++) {
            b[16 + i] = (byte) (width >> (24 - 8 * i));
            b[20 + i] = (byte) (height >> (24 - 8 * i));
        }
        return b;
    }

    @Test
    void acceptsPngJpegAndWebpAndShowsThemOnTheMessage() throws Exception {
        String[] t = ticket();
        playerUpload(t, FeedbackImages.PNG);
        playerUpload(t, FeedbackImages.JPEG);
        playerUpload(t, FeedbackImages.WEBP);
        assertEquals(3, files());
        mvc.perform(as(get(PLAYER_API + "/tickets/" + t[0]), PLAYER)).andExpect(jsonPath("$.messages[0].images.length()").value(3))
                .andExpect(jsonPath("$.messages[0].images[0].width").value(1))
                .andExpect(jsonPath("$.messages[0].images[0].height").value(1));
        assertEquals(3, db.count("SELECT count(*) FROM feedback_image"));
        expectPlayerUpload(t, t[1], FeedbackImages.PNG, 409, "TOO_MANY_IMAGES");
        assertEquals(3, files());
    }

    @Test
    void rejectsDisguisedOversizedAndMisplacedUploadsEachWithItsOwnCode() throws Exception {
        String[] t = ticket();
        String message = t[1];
        expectPlayerUpload(t, message, "<html><script>alert(1)</script></html>".getBytes(), 400, "IMAGE_TYPE_REJECTED");
        expectPlayerUpload(t, message, "<svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes(), 400, "IMAGE_TYPE_REJECTED");
        expectPlayerUpload(t, message, "GIF89a\u0001\u0000\u0001\u0000\u0000\u0000;".getBytes(), 400, "IMAGE_TYPE_REJECTED");
        expectPlayerUpload(t, message, pngOfSize(10000, 10000), 400, "IMAGE_DIMENSIONS_REJECTED");
        expectPlayerUpload(t, message, pngOfSize(5121, 10), 400, "IMAGE_DIMENSIONS_REJECTED");
        byte[] big = java.util.Arrays.copyOf(FeedbackImages.PNG, 5 * 1024 * 1024 + 1);
        expectPlayerUpload(t, message, big, 413, "IMAGE_TOO_LARGE");
        mvc.perform(as(post(PLAYER_API + "/tickets/" + t[0] + "/messages/" + message + "/images").contentType("multipart/form-data"), PLAYER))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("INVALID_REQUEST"));
        mvc.perform(as(multipart(PLAYER_API + "/tickets/" + t[0] + "/messages/" + message + "/images")
                        .file(new MockMultipartFile("other", "x.png", "image/png", FeedbackImages.PNG)), PLAYER))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("INVALID_REQUEST"));
        assertEquals(0, files());
        assertEquals(0, db.count("SELECT count(*) FROM feedback_image"));

        // someone else's ticket and message: 404; the operator's message: 403
        mvc.perform(as(upload(PLAYER_API + "/tickets/" + t[0] + "/messages/" + message + "/images", "x.png", FeedbackImages.PNG), OTHER))
                .andExpect(status().isNotFound());
        String operator = operatorMessage(t[0]);
        expectPlayerUpload(t, operator, FeedbackImages.PNG, 403, "NOT_MESSAGE_AUTHOR");
        expectPlayerUpload(t, UUID.randomUUID().toString(), FeedbackImages.PNG, 404, "TICKET_NOT_FOUND");

        // after 10 minutes
        now.set(now.get().plus(Duration.ofMinutes(10)).plusSeconds(2));
        expectPlayerUpload(t, message, FeedbackImages.PNG, 409, "IMAGE_WINDOW_CLOSED");

        // closed ticket
        String[] second = ticket();
        mvc.perform(asOwner(post(OPERATOR_API + "/tickets/" + second[0] + "/close"))).andExpect(status().isNoContent());
        expectPlayerUpload(second, second[1], FeedbackImages.PNG, 409, "TICKET_CLOSED");
        assertEquals(0, files());
    }

    @Test
    void theOperatorAttachesOnlyToTheirOwnMessage() throws Exception {
        String[] t = ticket();
        String operator = operatorMessage(t[0]);
        mvc.perform(asOwner(upload(OPERATOR_API + "/tickets/" + t[0] + "/messages/" + t[1] + "/images", "a.png", FeedbackImages.PNG)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("NOT_MESSAGE_AUTHOR"));
        mvc.perform(upload(OPERATOR_API + "/tickets/" + t[0] + "/messages/" + operator + "/images", "a.png", FeedbackImages.PNG)
                        .header("Origin", ORIGIN))
                .andExpect(status().isUnauthorized());
        mvc.perform(asOwner(upload(OPERATOR_API + "/tickets/" + t[0] + "/messages/" + operator + "/images", "a.png", FeedbackImages.PNG)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").exists());
        assertEquals(1, files());
    }

    @Test
    void downloadSendsTheServersTypeAndSafeHeadersAndKeepsTheUploadedNameOut() throws Exception {
        String[] t = ticket();
        MvcResult up = mvc.perform(as(upload(PLAYER_API + "/tickets/" + t[0] + "/messages/" + t[1] + "/images",
                "my-secret-name.html", FeedbackImages.JPEG), PLAYER)).andExpect(status().isCreated()).andReturn();
        String id = JsonPath.read(up.getResponse().getContentAsString(), "$.id");

        for (var request : List.of(as(get(PLAYER_API + "/images/" + id), PLAYER), asOwner(get(OPERATOR_API + "/images/" + id)))) {
            MvcResult r = mvc.perform(request.header("Accept", "*/*")).andExpect(status().isOk())
                    .andExpect(header().string("Content-Type", "image/jpeg"))
                    .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                    .andExpect(header().string("Content-Security-Policy", "sandbox; default-src 'none'"))
                    .andExpect(header().string("Content-Disposition", "inline; filename=\"screenshot.jpg\""))
                    .andReturn();
            assertEquals(List.of("private, max-age=3600"), r.getResponse().getHeaders("Cache-Control"));
            assertTrue(java.util.Arrays.equals(FeedbackImages.JPEG, r.getResponse().getContentAsByteArray()));
        }
        mvc.perform(as(get(PLAYER_API + "/images/" + id), OTHER)).andExpect(status().isNotFound());
        mvc.perform(as(get(PLAYER_API + "/images/" + UUID.randomUUID()), PLAYER)).andExpect(status().isNotFound());
        mvc.perform(as(get(PLAYER_API + "/images/not-a-uuid"), PLAYER)).andExpect(status().isNotFound());
        mvc.perform(get(OPERATOR_API + "/images/" + id)).andExpect(status().isUnauthorized());

        try (Stream<Path> s = Files.list(dir)) {
            assertEquals(List.of(id + ".jpg"), s.map(p -> p.getFileName().toString()).toList());
        }
        assertFalse(db.text("SELECT media_type || bytes || width || height FROM feedback_image").contains("secret"));
    }

    @Test
    void operatorDeletesOneImageThenAllEachLeavingOneSystemMessageTheTicketShows() throws Exception {
        String[] t = ticket();
        String first = playerUpload(t, FeedbackImages.PNG);
        playerUpload(t, FeedbackImages.JPEG);
        playerUpload(t, FeedbackImages.WEBP);

        mvc.perform(asOwner(delete(OPERATOR_API + "/images/" + first))).andExpect(status().isNoContent());
        assertEquals(2, files());
        assertEquals(1, db.count("SELECT count(*) FROM feedback_message WHERE system_event = 'IMAGES_REMOVED'"));
        mvc.perform(asOwner(delete(OPERATOR_API + "/images/" + first))).andExpect(status().isNotFound());

        now.set(now.get().plus(Duration.ofSeconds(5)));
        mvc.perform(asOwner(delete(OPERATOR_API + "/tickets/" + t[0] + "/images"))).andExpect(status().isNoContent());
        assertEquals(0, files());
        assertEquals(0, db.count("SELECT count(*) FROM feedback_image"));
        assertEquals(2, db.count("SELECT count(*) FROM feedback_message WHERE system_event = 'IMAGES_REMOVED'"));
        mvc.perform(asOwner(delete(OPERATOR_API + "/tickets/" + t[0] + "/images"))).andExpect(status().isNoContent());
        assertEquals(2, db.count("SELECT count(*) FROM feedback_message WHERE system_event = 'IMAGES_REMOVED'"), "nothing left: no new line");

        mvc.perform(as(get(PLAYER_API + "/tickets/" + t[0]), PLAYER))
                .andExpect(jsonPath("$.messages[1].author").value("SYSTEM"))
                .andExpect(jsonPath("$.messages[1].systemEvent").value("IMAGES_REMOVED"))
                .andExpect(jsonPath("$.messages[1].text").value("1"))
                .andExpect(jsonPath("$.messages[2].text").value("2"))
                .andExpect(jsonPath("$.messages[0].images.length()").value(0));
        mvc.perform(delete(OPERATOR_API + "/images/" + first).header("Origin", ORIGIN)).andExpect(status().isUnauthorized());
        mvc.perform(asOwner(delete(OPERATOR_API + "/tickets/" + UUID.randomUUID() + "/images"))).andExpect(status().isNotFound());
    }

    @Test
    void retentionKeepsFilesOfATicketThatGotAReplyWhileItWasBeingPurged() throws Exception {
        String[] t = ticket();
        playerUpload(t, FeedbackImages.PNG);
        now.set(now.get().plus(Duration.ofDays(91)));
        try (var con = repo.Db.open()) {
            con.setAutoCommit(false);
            // a reply in flight: it holds the ticket row and refreshes its last activity
            try (var ps = con.prepareStatement("UPDATE feedback_ticket SET last_message_at = ? WHERE id = ?")) {
                ps.setTimestamp(1, java.sql.Timestamp.from(now.get()));
                ps.setObject(2, UUID.fromString(t[0]));
                ps.executeUpdate();
            }
            var purge = java.util.concurrent.CompletableFuture.runAsync(service::purgeExpired);
            Thread.sleep(500);
            assertFalse(purge.isDone(), "the purge waits for the ticket lock");
            con.commit();
            purge.get(10, java.util.concurrent.TimeUnit.SECONDS);
        }
        assertEquals(1, files());
        assertEquals(1, db.count("SELECT count(*) FROM feedback_image"));
        assertEquals(1, db.count("SELECT count(*) FROM feedback_ticket"));
    }

    @Test
    void deletingTicketsRetentionAndCachedDataRemoveTheFiles() throws Exception {
        String[] byPlayer = ticket();
        playerUpload(byPlayer, FeedbackImages.PNG);
        mvc.perform(as(delete(PLAYER_API + "/tickets/" + byPlayer[0]), PLAYER)).andExpect(status().isNoContent());
        assertEquals(0, files());

        String[] byOperator = ticket();
        playerUpload(byOperator, FeedbackImages.PNG);
        mvc.perform(asOwner(delete(OPERATOR_API + "/tickets/" + byOperator[0]))).andExpect(status().isNoContent());
        assertEquals(0, files());

        String[] old = ticket();
        playerUpload(old, FeedbackImages.PNG);
        now.set(now.get().plus(Duration.ofDays(91)));
        service.purgeExpired();
        assertEquals(0, files());
        assertEquals(0, db.count("SELECT count(*) FROM feedback_image"));

        String[] account = ticket();
        playerUpload(account, FeedbackImages.PNG);
        db.exec("INSERT INTO account_registry(account_id) VALUES ('" + PLAYER + "')");
        try (var tasks = new web.task.BackgroundTaskService()) {
            var access = new AccountAccessService(key -> { throw new IllegalStateException(); }, new AccountSessions(clock, 4));
            var coordinator = new application.ScopedAccountRefreshCoordinator(
                    new application.AccountRefreshService(new sync.AccountRefreshGateway() {}),
                    new web.BackgroundTaskServiceTasks(tasks), access, key -> url -> null);
            assertEquals(application.AccountDataDeletionService.Result.DELETED,
                    new application.AccountDataDeletionService(access, coordinator).withImageCleanup(service::removeFiles)
                            .delete(model.AccountScope.of(PLAYER), 0));
        }
        assertEquals(0, files());
        assertEquals(0, db.count("SELECT count(*) FROM feedback_image"));
    }

    @Test
    void theOrphanCheckRemovesOldFilesWithoutARowAndKeepsRowsAndFreshFiles() throws Exception {
        String[] t = ticket();
        String kept = playerUpload(t, FeedbackImages.PNG);
        UUID orphan = UUID.randomUUID();
        store.write(orphan, "png", new byte[] {1});
        Files.writeString(dir.resolve(orphan + ".tmp"), "partial");

        now.set(Instant.now());
        service.removeOrphanFiles();
        assertEquals(3, files(), "files younger than an hour are never touched");

        now.set(Instant.now().plus(Duration.ofHours(2)));
        service.removeOrphanFiles();
        try (Stream<Path> s = Files.list(dir)) {
            assertEquals(List.of(kept + ".png"), s.map(p -> p.getFileName().toString()).toList());
        }
    }

    @Test
    void theStorageCapAnswers507AndTheOperatorCanStillDelete() throws Exception {
        build(FeedbackImages.PNG.length * 2L);
        String[] t = ticket();
        String first = playerUpload(t, FeedbackImages.PNG);
        playerUpload(t, FeedbackImages.PNG);
        expectPlayerUpload(t, t[1], FeedbackImages.PNG, 507, "FEEDBACK_STORAGE_FULL");
        mvc.perform(asOwner(delete(OPERATOR_API + "/images/" + first))).andExpect(status().isNoContent());
        assertEquals(1, files());
    }

    @Test
    void thirtyImagesPerAccountAndDayThen429EvenAfterTheyAreDeleted() throws Exception {
        String[] t = ticket();
        String[] message = {t[0], t[1]};
        for (int post = 0; post < 10; post++) {
            for (int i = 0; i < 3; i++) playerUpload(message, FeedbackImages.PNG);
            if (post == 9) break;
            now.set(now.get().plus(Duration.ofMinutes(1)));
            MvcResult r = mvc.perform(as(post(PLAYER_API + "/tickets/" + t[0] + "/messages"), PLAYER)
                    .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"more\"}")).andExpect(status().isCreated()).andReturn();
            message[1] = JsonPath.read(r.getResponse().getContentAsString(), "$.id");
        }
        assertEquals(30, db.count("SELECT count(*) FROM feedback_image"));
        mvc.perform(asOwner(delete(OPERATOR_API + "/tickets/" + t[0] + "/images"))).andExpect(status().isNoContent());
        mvc.perform(as(upload(PLAYER_API + "/tickets/" + t[0] + "/messages/" + message[1] + "/images", "x.png", FeedbackImages.PNG), PLAYER))
                .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.error").value("FEEDBACK_RATE_LIMITED"))
                .andExpect(header().exists("Retry-After"));
        assertEquals(0, files());
    }

    @Test
    void aFailedRowInsertRemovesTheFileAgain() throws Exception {
        String[] t = ticket();
        db.exec("ALTER TABLE feedback_image ADD CONSTRAINT never CHECK (width < 0)");
        mvc.perform(as(upload(PLAYER_API + "/tickets/" + t[0] + "/messages/" + t[1] + "/images", "x.png", FeedbackImages.PNG), PLAYER))
                .andExpect(status().is5xxServerError());
        assertEquals(0, files());
    }
}
