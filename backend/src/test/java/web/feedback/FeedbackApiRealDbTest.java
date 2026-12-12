package web.feedback;

import application.FeedbackTicketService;
import application.access.AccountAccessService;
import application.access.AccountSessions;
import application.access.OwnerPolicy;
import com.jayway.jsonpath.JsonPath;
import domain.access.AccountGrant;
import domain.access.AccountProof;
import domain.access.InvalidCredentialException;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import support.FeedbackTestSchema;
import web.access.AccountAccessHttp;
import web.access.OwnerAccess;
import web.access.RequestAccountContext;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP contract of the player and operator feedback routes over a real PostgreSQL schema. */
class FeedbackApiRealDbTest {
    private static final String ORIGIN = "http://localhost";
    private static final UUID PLAYER = UUID.fromString("10000000-0000-0000-0000-00000000000a");
    private static final UUID OTHER = UUID.fromString("20000000-0000-0000-0000-00000000000b");
    private static final String OWNER = "aaaaaaaa-1111-2222-3333-444444444444";

    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-12T10:00:00Z"));
    private final Clock clock = new Clock() {
        public ZoneOffset getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return this; }
        public Instant instant() { return now.get(); }
    };
    private final List<String> bodies = new ArrayList<>();
    private FeedbackTestSchema db;
    private MockMvc mvc;
    private AccountSessions sessions;

    @BeforeEach
    void setUp() throws Exception {
        db = new FeedbackTestSchema();
        sessions = new AccountSessions(Clock.systemUTC(), 8);
        var access = new AccountAccessService(key -> { throw new InvalidCredentialException("no"); }, sessions);
        var http = new AccountAccessHttp("");
        var service = new FeedbackTicketService(clock, new infra.feedback.FilesystemScreenshotStore(java.nio.file.Path.of(System.getProperty("java.io.tmpdir"), "fb-" + UUID.randomUUID())), 1L << 30);
        mvc = MockMvcBuilders.standaloneSetup(new FeedbackApiController(service, http),
                        new OwnerFeedbackApiController(service, new OwnerAccess(access, new OwnerPolicy(OWNER)), http))
                .setControllerAdvice(new FeedbackApiExceptionHandler()).build();
    }

    @AfterEach
    void tearDown() throws Exception { db.close(); }

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, UUID account, String name) {
        return b.requestAttr(RequestAccountContext.ATTRIBUTE, new application.access.AccountContext(
                account.toString(), Set.of(), Set.of(), "ctx", Instant.parse("2099-01-01T00:00:00Z"), name));
    }

    private MockHttpServletRequestBuilder asPlayer(MockHttpServletRequestBuilder b) { return as(b, PLAYER, "Player.1234"); }

    private MockHttpServletRequestBuilder asOwner(MockHttpServletRequestBuilder b) {
        var issued = sessions.establish(new AccountProof(OWNER, Set.of(AccountGrant.ACCOUNT), Set.of(), null));
        return b.cookie(new Cookie(AccountAccessHttp.SESSION_COOKIE, issued.sessionId()))
                .header(AccountAccessHttp.ACCESS_CONTEXT_HEADER, issued.context().accessContext());
    }

    private MvcResult send(MockHttpServletRequestBuilder request) throws Exception {
        MvcResult result = mvc.perform(request).andReturn();
        bodies.add(result.getResponse().getContentAsString());
        return result;
    }

    private static String ticketJson(String title, String text, boolean replyInGame, boolean consent) {
        return "{\"kind\":\"BUG\",\"title\":" + quote(title) + ",\"text\":" + quote(text) + ",\"replyInGame\":"
                + replyInGame + ",\"consent\":" + consent + ",\"clientInfo\":\"Firefox\"}";
    }

    private static String quote(String s) { return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""; }

    private String createTicket(MockHttpServletRequestBuilder as, String json) throws Exception {
        MvcResult r = send(as.header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON).content(json));
        assertEquals(201, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        now.set(now.get().plus(Duration.ofMinutes(1)));
        return JsonPath.read(r.getResponse().getContentAsString(), "$.id");
    }

    @Test
    void playerCreatesListsReadsRepliesAndDeletesOwnTicket() throws Exception {
        String id = createTicket(asPlayer(post("/api/account/feedback/tickets")), ticketJson("Title", "Text", false, true));
        send(asPlayer(get("/api/account/feedback/tickets")));
        mvc.perform(asPlayer(get("/api/account/feedback/tickets"))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$[0].id").value(id)).andExpect(jsonPath("$[0].number").value(1))
                .andExpect(jsonPath("$[0].status").value("OPEN")).andExpect(jsonPath("$[0].unread").value(false));
        mvc.perform(asPlayer(get("/api/account/feedback/unread"))).andExpect(jsonPath("$.count").value(0));
        mvc.perform(asPlayer(post("/api/account/feedback/tickets/" + id + "/messages").header("Origin", ORIGIN)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"More\"}")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.author").value("USER"));
        send(asPlayer(get("/api/account/feedback/tickets/" + id)));
        mvc.perform(asPlayer(get("/api/account/feedback/tickets/" + id))).andExpect(jsonPath("$.messages.length()").value(2));
        mvc.perform(asPlayer(delete("/api/account/feedback/tickets/" + id).header("Origin", ORIGIN)))
                .andExpect(status().isNoContent());
        mvc.perform(asPlayer(get("/api/account/feedback/tickets/" + id))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DELETED")).andExpect(jsonPath("$.deletedBy").value("USER"))
                .andExpect(jsonPath("$.title").doesNotExist()).andExpect(jsonPath("$.messages").doesNotExist())
                .andExpect(jsonPath("$.kind").doesNotExist());
        mvc.perform(asPlayer(delete("/api/account/feedback/tickets/" + id).header("Origin", ORIGIN)))
                .andExpect(status().isNoContent());
        mvc.perform(asPlayer(post("/api/account/feedback/tickets/" + id + "/messages").header("Origin", ORIGIN)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"late\"}")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("TICKET_CLOSED"));
    }

    @Test
    void anotherAccountsTicketAndMalformedIdsAnswer404() throws Exception {
        String id = createTicket(asPlayer(post("/api/account/feedback/tickets")), ticketJson("T", "X", false, true));
        for (String foreign : new String[] {id, UUID.randomUUID().toString(), "not-a-uuid"}) {
            var other = as(get("/api/account/feedback/tickets/" + foreign), OTHER, null);
            if (!foreign.equals(id)) other = asPlayer(get("/api/account/feedback/tickets/" + foreign));
            mvc.perform(other).andExpect(status().isNotFound()).andExpect(jsonPath("$.error").value("TICKET_NOT_FOUND"));
        }
        mvc.perform(as(post("/api/account/feedback/tickets/" + id + "/messages").header("Origin", ORIGIN)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"hi\"}"), OTHER, null))
                .andExpect(status().isNotFound());
        mvc.perform(as(delete("/api/account/feedback/tickets/" + id).header("Origin", ORIGIN), OTHER, null))
                .andExpect(status().isNotFound());
        mvc.perform(as(get("/api/account/feedback/tickets"), OTHER, null)).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void requestsAreValidatedAndAuthorCannotBeSet() throws Exception {
        var create = asPlayer(post("/api/account/feedback/tickets")).header("Origin", ORIGIN)
                .contentType(MediaType.APPLICATION_JSON);
        mvc.perform(asPlayer(post("/api/account/feedback/tickets")).contentType(MediaType.APPLICATION_JSON)
                        .content(ticketJson("T", "X", false, true)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("ORIGIN_REJECTED"));
        mvc.perform(asPlayer(post("/api/account/feedback/tickets")).header("Origin", "http://evil.example")
                        .contentType(MediaType.APPLICATION_JSON).content(ticketJson("T", "X", false, true)))
                .andExpect(status().isForbidden());
        for (String bad : new String[] {ticketJson("T", "X", false, false), ticketJson("T", "", false, true),
                ticketJson("T", "x".repeat(4001), false, true), ticketJson("", "X", false, true),
                "{not json", "{\"kind\":\"NOPE\",\"title\":\"t\",\"text\":\"x\",\"consent\":true}"}) {
            mvc.perform(asPlayer(post("/api/account/feedback/tickets")).header("Origin", ORIGIN)
                            .contentType(MediaType.APPLICATION_JSON).content(bad))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("INVALID_REQUEST"));
        }
        assertEquals(0, db.count("SELECT count(*) FROM feedback_ticket"));

        mvc.perform(create.content("{\"kind\":\"IDEA\",\"title\":\"T\",\"text\":\"X\",\"consent\":true,"
                        + "\"author\":\"OPERATOR\",\"accountId\":\"" + OTHER + "\",\"status\":\"CLOSED\"}"))
                .andExpect(status().isCreated());
        assertEquals("USER", db.text("SELECT author FROM feedback_message"));
        assertEquals("OPEN", db.text("SELECT status FROM feedback_ticket"));
        assertEquals(PLAYER.toString(), db.text("SELECT account_id::text FROM feedback_ticket"));
    }

    @Test
    void rateLimitAnswers429WithRetryAfterAndOpenTicketCapAnswers409() throws Exception {
        String id = createTicket(asPlayer(post("/api/account/feedback/tickets")), ticketJson("T", "X", false, true));
        now.set(now.get().minus(Duration.ofSeconds(50))); // 10 s after the first post
        mvc.perform(asPlayer(post("/api/account/feedback/tickets/" + id + "/messages").header("Origin", ORIGIN)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"fast\"}")))
                .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.error").value("FEEDBACK_RATE_LIMITED"))
                .andExpect(jsonPath("$.retryAfterSeconds").value(20)).andExpect(header().string("Retry-After", "20"));
        now.set(now.get().plus(Duration.ofMinutes(1)));
        for (int i = 1; i < 5; i++) createTicket(asPlayer(post("/api/account/feedback/tickets")), ticketJson("T" + i, "X", false, true));
        mvc.perform(asPlayer(post("/api/account/feedback/tickets")).header("Origin", ORIGIN)
                        .contentType(MediaType.APPLICATION_JSON).content(ticketJson("Sixth", "X", false, true)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("TOO_MANY_OPEN_TICKETS"));
    }

    @Test
    void operatorRoutesRequireOwnerAndSameOriginForChanges() throws Exception {
        String id = createTicket(asPlayer(post("/api/account/feedback/tickets")), ticketJson("T", "X", true, true));
        mvc.perform(get("/api/system/feedback/tickets")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("SESSION_REQUIRED"));
        var other = sessions.establish(new AccountProof(PLAYER.toString(), Set.of(AccountGrant.ACCOUNT), Set.of(), null));
        for (var request : List.of(get("/api/system/feedback/tickets"), get("/api/system/feedback/unread"),
                get("/api/system/feedback/tickets/" + id))) {
            mvc.perform(request.cookie(new Cookie(AccountAccessHttp.SESSION_COOKIE, other.sessionId()))
                            .header(AccountAccessHttp.ACCESS_CONTEXT_HEADER, other.context().accessContext()))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("OWNER_REQUIRED"));
        }
        String base = "/api/system/feedback/tickets/" + id;
        List<java.util.function.Supplier<MockHttpServletRequestBuilder>> changes = List.of(
                () -> post(base + "/messages").contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"x\"}"),
                () -> post(base + "/close"), () -> post(base + "/reopen"), () -> delete(base));
        for (var change : changes) {
            mvc.perform(asOwner(change.get())).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error").value("ORIGIN_REJECTED"));
            mvc.perform(change.get().header("Origin", ORIGIN).cookie(new Cookie(AccountAccessHttp.SESSION_COOKIE, other.sessionId()))
                            .header(AccountAccessHttp.ACCESS_CONTEXT_HEADER, other.context().accessContext()))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("OWNER_REQUIRED"));
            mvc.perform(change.get().header("Origin", ORIGIN)).andExpect(status().isUnauthorized());
        }
        assertEquals("OPEN", db.text("SELECT status FROM feedback_ticket"));
    }

    @Test
    void tombstoneSummariesCarryOnlyTheUnreadMarkerAndOperatorOpeningClearsIt() throws Exception {
        String byPlayer = createTicket(asPlayer(post("/api/account/feedback/tickets")), ticketJson("P", "X", false, true));
        String byOperator = createTicket(asPlayer(post("/api/account/feedback/tickets")), ticketJson("O", "X", false, true));
        send(asOwner(get("/api/system/feedback/tickets/" + byPlayer)));
        send(asOwner(get("/api/system/feedback/tickets/" + byOperator)));
        mvc.perform(asPlayer(delete("/api/account/feedback/tickets/" + byPlayer).header("Origin", ORIGIN)))
                .andExpect(status().isNoContent());
        mvc.perform(asOwner(delete("/api/system/feedback/tickets/" + byOperator).header("Origin", ORIGIN)))
                .andExpect(status().isNoContent());

        mvc.perform(asOwner(get("/api/system/feedback/unread"))).andExpect(jsonPath("$.count").value(1));
        mvc.perform(asOwner(get("/api/system/feedback/tickets?status=deleted")))
                .andExpect(jsonPath("$[?(@.id=='" + byPlayer + "')].unread").value(true))
                .andExpect(jsonPath("$[?(@.id=='" + byOperator + "')].unread").value(false));
        send(asOwner(get("/api/system/feedback/tickets/" + byPlayer)));
        mvc.perform(asOwner(get("/api/system/feedback/unread"))).andExpect(jsonPath("$.count").value(0));
        mvc.perform(asOwner(get("/api/system/feedback/tickets?status=deleted")))
                .andExpect(jsonPath("$[?(@.id=='" + byPlayer + "')].unread").value(false));

        mvc.perform(asPlayer(get("/api/account/feedback/tickets")))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].unread").value(false)).andExpect(jsonPath("$[1].unread").value(false))
                .andExpect(jsonPath("$[0].kind").doesNotExist()).andExpect(jsonPath("$[0].title").doesNotExist())
                .andExpect(jsonPath("$[0].replyInGame").doesNotExist()).andExpect(jsonPath("$[0].messages").doesNotExist())
                .andExpect(jsonPath("$[0].accountName").doesNotExist());
    }

    @Test
    void operatorSeesAccountNameOnlyWithReplyInGameAndNeverTheGuid() throws Exception {
        String withName = createTicket(asPlayer(post("/api/account/feedback/tickets")), ticketJson("With", "X", true, true));
        String without = createTicket(asPlayer(post("/api/account/feedback/tickets")), ticketJson("Without", "X", false, true));
        mvc.perform(asOwner(get("/api/system/feedback/unread"))).andExpect(jsonPath("$.count").value(2));
        mvc.perform(asOwner(get("/api/system/feedback/tickets/" + withName))).andExpect(status().isOk())
                .andExpect(jsonPath("$.accountName").value("Player.1234")).andExpect(jsonPath("$.replyInGame").value(true))
                .andExpect(jsonPath("$.clientInfo").value("Firefox")).andExpect(jsonPath("$.messages.length()").value(1));
        send(asOwner(get("/api/system/feedback/tickets/" + withName)));
        mvc.perform(asOwner(get("/api/system/feedback/tickets/" + without))).andExpect(status().isOk())
                .andExpect(jsonPath("$.accountName").doesNotExist()).andExpect(jsonPath("$.replyInGame").value(false));
        send(asOwner(get("/api/system/feedback/tickets/" + without)));
        mvc.perform(asOwner(get("/api/system/feedback/unread"))).andExpect(jsonPath("$.count").value(0));
        mvc.perform(asOwner(get("/api/system/feedback/tickets?status=open"))).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(asOwner(get("/api/system/feedback/tickets?status=nope"))).andExpect(status().isBadRequest());
        send(asOwner(get("/api/system/feedback/tickets?status=all")));

        mvc.perform(asOwner(post("/api/system/feedback/tickets/" + withName + "/messages").header("Origin", ORIGIN)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"Hello\",\"author\":\"USER\"}")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.author").value("OPERATOR"));
        mvc.perform(asPlayer(get("/api/account/feedback/unread"))).andExpect(jsonPath("$.count").value(1));
        mvc.perform(asOwner(post("/api/system/feedback/tickets/" + withName + "/close").header("Origin", ORIGIN)))
                .andExpect(status().isNoContent());
        mvc.perform(asOwner(post("/api/system/feedback/tickets/" + withName + "/reopen").header("Origin", ORIGIN)))
                .andExpect(status().isNoContent());
        mvc.perform(asOwner(delete("/api/system/feedback/tickets/" + without).header("Origin", ORIGIN)))
                .andExpect(status().isNoContent());
        mvc.perform(asOwner(get("/api/system/feedback/tickets/" + without))).andExpect(jsonPath("$.deletedBy").value("OPERATOR"))
                .andExpect(jsonPath("$.accountName").doesNotExist()).andExpect(jsonPath("$.title").doesNotExist());
        send(asOwner(get("/api/system/feedback/tickets?status=deleted")));
        send(asPlayer(get("/api/account/feedback/tickets")));

        assertFalse(bodies.isEmpty());
        for (String body : bodies) {
            assertFalse(body.toLowerCase().contains(PLAYER.toString()), "the account GUID must never be returned");
            assertFalse(body.toLowerCase().contains("accountid"), body);
        }
    }

    @Test
    void scriptAndImageMarkupComeBackByteIdentical() throws Exception {
        String script = "<script>alert(1)</script>";
        String img = "<img src=x onerror=alert(1)>";
        String id = createTicket(asPlayer(post("/api/account/feedback/tickets")), ticketJson(script, img, false, true));
        MvcResult r = send(asPlayer(get("/api/account/feedback/tickets/" + id)));
        assertEquals(script, JsonPath.read(r.getResponse().getContentAsString(), "$.title"));
        assertEquals(img, JsonPath.read(r.getResponse().getContentAsString(), "$.messages[0].text"));
        assertTrue(r.getResponse().getContentType().startsWith("application/json"));
    }
}
