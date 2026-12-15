package api.tp;

import static org.junit.jupiter.api.Assertions.assertEquals;

import api.Gw2ApiRequestRecorder;
import api.MutableClock;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class EctoSendPointCountTest {
    @Test
    void liveTpPriceFetchCountsUnderCommerce() throws Exception {
        var clock = new MutableClock(Instant.parse("2026-12-15T10:00:10Z"));
        Gw2ApiRequestRecorder.resetForTest(clock);
        try (TpHttpTestServer server = new TpHttpTestServer()) {
            server.reply(200, "[]");
            new EctoLivePriceGateway(HttpClient.newHttpClient(), server.base()).fetchQuotes(1, 2);
        } finally {
            clock.advance(Duration.ofMinutes(2));
        }
        var rows = Gw2ApiRequestRecorder.drainClosed();
        Gw2ApiRequestRecorder.resetForTest(Clock.systemUTC());
        assertEquals(1, rows.size());
        assertEquals("commerce", rows.get(0).endpoint());
        assertEquals(1, rows.get(0).ok());
    }
}
