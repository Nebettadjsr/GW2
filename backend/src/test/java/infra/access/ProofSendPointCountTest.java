package infra.access;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import api.Gw2ApiRequestRecorder;
import api.MutableClock;
import domain.access.InvalidCredentialException;
import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class ProofSendPointCountTest {
    @Test
    void accountProofCountsUnderAccount() throws Exception {
        var clock = new MutableClock(Instant.parse("2026-12-15T10:00:10Z"));
        Gw2ApiRequestRecorder.resetForTest(clock);
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> { ex.sendResponseHeaders(401, -1); ex.close(); });
        server.start();
        try {
            var adapter = new Gw2AccountProofAdapter("http://127.0.0.1:" + server.getAddress().getPort(), clock);
            assertThrows(InvalidCredentialException.class, () -> adapter.prove("some-key"));
        } finally {
            server.stop(0);
            clock.advance(Duration.ofMinutes(2));
        }
        var rows = Gw2ApiRequestRecorder.drainClosed();
        Gw2ApiRequestRecorder.resetForTest(Clock.systemUTC());
        assertEquals(1, rows.size());
        assertEquals("account", rows.get(0).endpoint());
        assertEquals(1, rows.get(0).errors());
    }
}
