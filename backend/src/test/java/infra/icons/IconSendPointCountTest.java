package infra.icons;

import static org.junit.jupiter.api.Assertions.assertEquals;

import api.Gw2ApiRequestRecorder;
import api.MutableClock;
import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import domain.icons.IconSource;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class IconSendPointCountTest {
    @Test
    void iconFetchCountsUnderIcons() throws Exception {
        var clock = new MutableClock(Instant.parse("2026-12-15T10:00:10Z"));
        Gw2ApiRequestRecorder.resetForTest(clock);
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> { ex.sendResponseHeaders(404, -1); ex.close(); });
        server.start();
        try {
            new HttpIconImageFetcher(HttpClient.newHttpClient()).fetch(new IconSource(
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/file/ABCD/1.png", "0".repeat(64), "png"));
        } finally {
            server.stop(0);
            clock.advance(Duration.ofMinutes(2));
        }
        var rows = Gw2ApiRequestRecorder.drainClosed();
        Gw2ApiRequestRecorder.resetForTest(Clock.systemUTC());
        assertEquals(1, rows.size());
        assertEquals("icons", rows.get(0).endpoint());
        assertEquals(1, rows.get(0).notFound());
        assertEquals(0, rows.get(0).errors());
    }
}
