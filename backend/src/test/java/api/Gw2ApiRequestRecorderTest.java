package api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.sun.net.httpserver.HttpServer;
import domain.ops.Gw2ApiMinute;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class Gw2ApiRequestRecorderTest {
    private static final Instant T0 = Instant.parse("2026-12-15T10:00:10Z");
    private final MutableClock clock = new MutableClock(T0);
    private HttpServer server;
    private volatile int status = 200;

    @BeforeEach
    void start() throws Exception {
        Gw2ApiRequestRecorder.resetForTest(clock);
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> {
            byte[] body = "[]".getBytes();
            ex.sendResponseHeaders(status, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
        Gw2ApiRequestRecorder.resetForTest(Clock.systemUTC());
    }

    private String url(String path) { return "http://127.0.0.1:" + server.getAddress().getPort() + path; }

    private List<Gw2ApiMinute> closed() {
        clock.advance(Duration.ofMinutes(5));
        return Gw2ApiRequestRecorder.drainClosed();
    }

    @Test
    void mixOfResultsAcrossTwoGroupsAndTwoMinutesYieldsExactlyTheExpectedRows() {
        Gw2ApiRequestRecorder.record("commerce", 200, 5_000_000);
        Gw2ApiRequestRecorder.record("commerce", 206, 9_000_000);
        Gw2ApiRequestRecorder.record("commerce", 404, 2_000_000);
        Gw2ApiRequestRecorder.record("commerce", 429, 1_000_000);
        Gw2ApiRequestRecorder.record("account", 500, 7_000_000);
        Gw2ApiRequestRecorder.record("account", 0, 12_000_000); // I/O failure or timeout
        clock.advance(Duration.ofMinutes(1));
        Gw2ApiRequestRecorder.record("commerce", 200, 3_000_000);
        Instant m1 = Instant.parse("2026-12-15T10:00:00Z");
        Instant m2 = Instant.parse("2026-12-15T10:01:00Z");
        assertEquals(List.of(
                new Gw2ApiMinute(m1, "account", 2, 0, 0, 2, 12, 0),
                new Gw2ApiMinute(m1, "commerce", 4, 2, 1, 0, 9, 1),
                new Gw2ApiMinute(m2, "commerce", 1, 1, 0, 0, 3, 0)), closed());
        assertEquals(List.of(), Gw2ApiRequestRecorder.drainClosed(), "drained minutes are gone");
    }

    @Test
    void theOpenMinuteIsNotDrained() {
        Gw2ApiRequestRecorder.record("items", 200, 1);
        assertEquals(List.of(), Gw2ApiRequestRecorder.drainClosed());
    }

    @Test
    void endpointMappingUsesThePathOnly() {
        assertEquals("commerce", Gw2ApiRequestRecorder.endpointOf("https://api.guildwars2.com/v2/commerce/prices?ids=1,2"));
        assertEquals("account", Gw2ApiRequestRecorder.endpointOf("https://api.guildwars2.com/v2/account/bank"));
        assertEquals("items", Gw2ApiRequestRecorder.endpointOf("https://api.guildwars2.com/v2/items?ids=5"));
        assertEquals("icons", Gw2ApiRequestRecorder.endpointOf("https://render.guildwars2.com/file/AB12/1.png"));
        assertEquals("other", Gw2ApiRequestRecorder.endpointOf("https://api.guildwars2.com/v2.json?v=latest"));
        assertEquals("other", Gw2ApiRequestRecorder.endpointOf("https://api.guildwars2.com/something/else"));
        assertEquals("other", Gw2ApiRequestRecorder.endpointOf("https://api.guildwars2.com/v2/12345"));
        assertEquals("other", Gw2ApiRequestRecorder.endpointOf("not a url"));
    }

    @Test
    void getPublicCountsOkAnd429AndErrorsThenAFailingRecorderChangesNothing() throws Exception {
        Gw2ApiClient.getPublic(url("/v2/items?ids=1"));
        status = 429;
        Gw2ApiClient.getPublicResponse(url("/v2/items?ids=2"));
        status = 500;
        assertThrows(RuntimeException.class, () -> Gw2ApiClient.getPublic(url("/v2/items?ids=3")));
        assertThrows(IOException.class, () -> Gw2ApiClient.getPublic("http://127.0.0.1:1/v2/items?ids=4"));
        List<Gw2ApiMinute> rows = closed();
        assertEquals(1, rows.size());
        Gw2ApiMinute row = rows.get(0);
        assertEquals("items", row.endpoint());
        assertEquals(List.of(4L, 1L, 1L, 2L), List.of(row.requests(), row.ok(), row.rateLimited(), row.errors()));
    }

    @Test
    void failingRecorderDoesNotChangeTheCallResult() throws Exception {
        Gw2ApiRequestRecorder.resetForTest(new Clock() {
            @Override public java.time.ZoneId getZone() { return java.time.ZoneId.of("UTC"); }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { throw new IllegalStateException("clock broke"); }
        });
        assertEquals("[]", Gw2ApiClient.getPublic(url("/v2/items?ids=1")).toString());
        status = 500;
        assertEquals(500, Gw2ApiClient.getPublicResponse(url("/v2/items?ids=1")).statusCode());
        assertThrows(IOException.class, () -> Gw2ApiClient.getPublic("http://127.0.0.1:1/v2/items"));
    }

    @Test
    void getAuthCountsUnderItsEndpointAndNeverRecordsTheKey() throws Exception {
        Gw2ApiClient.getAuth(url("/v2/account/bank"), "secret-key");
        status = 401;
        assertThrows(Gw2ApiClient.AuthRejectedException.class, () -> Gw2ApiClient.getAuth(url("/v2/account/bank"), "secret-key"));
        List<Gw2ApiMinute> rows = closed();
        assertEquals(1, rows.size());
        assertEquals("account", rows.get(0).endpoint());
        assertEquals(2, rows.get(0).requests());
        assertEquals(1, rows.get(0).ok());
        assertEquals(1, rows.get(0).errors());
        assertEquals(false, rows.toString().contains("secret"));
    }

    @Test
    void publicApiTransportCountsItsRequests() throws Exception {
        PublicApiTransport t = PublicApiTransport.bounded(HttpClient.newHttpClient(), 1024, Duration.ofSeconds(5));
        t.get(url("/v2/build"));
        List<Gw2ApiMinute> rows = closed();
        assertEquals(1, rows.size());
        assertEquals("build", rows.get(0).endpoint());
        assertEquals(1, rows.get(0).ok());
    }
}
