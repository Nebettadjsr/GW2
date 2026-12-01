package api.tp;

import api.TaskDeadline;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TpListingsApiTest {
    private TpHttpTestServer server;
    private final List<Long> sleeps = new ArrayList<>();

    @BeforeEach
    void setUp() throws IOException {
        server = new TpHttpTestServer();
        TpPriceApi.base = server.base();
        TpPriceApi.sleeper = sleeps::add;
    }

    @AfterEach
    void tearDown() {
        TpPriceApi.base = "https://api.guildwars2.com";
        TpPriceApi.sleeper = Thread::sleep;
        server.close();
    }

    @Test
    void fetchesTheListingsEndpointAndReturnsTheArray() throws Exception {
        server.reply(200, "[{\"id\":1,\"buys\":[],\"sells\":[]}]");
        JsonNode array = TpListingsApi.fetchBatch(List.of(1, 2), TaskDeadline.NONE);
        assertEquals(1, array.size());
        assertEquals(List.of("/v2/commerce/listings?ids=1,2"), server.requests());
    }

    @Test
    void retriesOn429LikeQuotes() throws Exception {
        server.reply(429, "slow down", "2").reply(200, "[]");
        assertTrue(TpListingsApi.fetchBatch(List.of(1), TaskDeadline.NONE).isEmpty());
        assertEquals(List.of(2000L), sleeps);
    }

    @Test
    void notFoundMeansNoItemHasListings() throws Exception {
        server.reply(404, "{\"text\":\"all ids provided are invalid\"}");
        assertTrue(TpListingsApi.fetchBatch(List.of(1), TaskDeadline.NONE).isEmpty());
    }

    @Test
    void answer206IsFlaggedPartialAnd200IsNot() throws Exception {
        server.reply(206, "[{\"id\":1,\"buys\":[],\"sells\":[]}]").reply(200, "[]").reply(404, "x");
        assertTrue(TpListingsApi.fetchAnswer(List.of(1, 2), TaskDeadline.NONE).partial());
        assertFalse(TpListingsApi.fetchAnswer(List.of(1), TaskDeadline.NONE).partial());
        assertFalse(TpListingsApi.fetchAnswer(List.of(1), TaskDeadline.NONE).partial());
    }

    @Test
    void serverErrorFails() {
        server.reply(500, "boom");
        assertThrows(RuntimeException.class, () -> TpListingsApi.fetchBatch(List.of(1), TaskDeadline.NONE));
    }

    @Test
    void rejectsMoreThanTwoHundredIds() {
        List<Integer> ids = IntStream.rangeClosed(1, 201).boxed().toList();
        assertThrows(IllegalArgumentException.class, () -> TpListingsApi.fetchBatch(ids, TaskDeadline.NONE));
        assertTrue(server.requests().isEmpty());
    }
}
