package sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import application.CalculationFreshness;
import application.CalculationInputVersions;
import domain.tp.OrderBook;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import repo.Db;
import repo.EnvConfig;
import repo.tp.OrderBookRepository;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Order-book storage, freshness, batching, failure and coverage against an isolated, fully migrated schema. */
class OrderBookSyncTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    private final String schema = "test_ob_" + UUID.randomUUID().toString().replace("-", "");
    private Connection con;

    @BeforeEach
    void setUp() throws Exception {
        con = DriverManager.getConnection(EnvConfig.require("DATABASE_URL"),
                EnvConfig.require("DATABASE_USER"), EnvConfig.require("DATABASE_PASSWORD"));
        try (Statement st = con.createStatement()) { st.execute("CREATE SCHEMA " + schema); }
        con.setSchema(schema);
        Flyway.configure().dataSource(EnvConfig.require("DATABASE_URL"), EnvConfig.require("DATABASE_USER"),
                        EnvConfig.require("DATABASE_PASSWORD"))
                .schemas(schema).defaultSchema(schema).locations("classpath:db/migration").load().migrate();
        System.setProperty(Db.TEST_SCHEMA_PROPERTY, schema);
    }

    @AfterEach
    void tearDown() throws Exception {
        OrderBookSync.upstream = api.tp.TpListingsApi::fetchBatch;
        System.clearProperty(Db.TEST_SCHEMA_PROPERTY);
        try (Statement st = con.createStatement()) { st.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE"); }
        finally { con.close(); }
    }

    /** The recorded fixture array's elements without the surrounding brackets. */
    private static String fixtureBody() throws Exception {
        String all = new String(OrderBookSyncTest.class.getResourceAsStream("/fixtures/commerce-listings-two-items.json").readAllBytes());
        return all.substring(all.indexOf('[') + 1, all.lastIndexOf(']'));
    }

    private static JsonNode json(String s) {
        try { return JSON.readTree(s); } catch (Exception e) { throw new AssertionError(e); }
    }

    private static String listing(int id, int price) {
        return "{\"id\":" + id + ",\"buys\":[{\"listings\":1,\"unit_price\":" + price + ",\"quantity\":4}],"
                + "\"sells\":[{\"listings\":1,\"unit_price\":" + (price + 1) + ",\"quantity\":6}]}";
    }

    private void age(int id, String interval) throws Exception {
        try (Statement st = con.createStatement()) {
            st.execute("UPDATE tp_order_books SET fetched_at = now() - interval '" + interval + "' WHERE item_id = " + id);
        }
    }

    @Test
    void roundTripStoresCumulativeLevelsAndNoListingsMarker() throws Exception {
        OrderBookSync.upstream = (batch, d) -> json("[" + fixtureBody() + "]");
        assertEquals(3, OrderBookSync.syncOrderBooks(Set.of(19721, 19700, 5)));

        Map<Integer, OrderBook.Stored> stored = OrderBookRepository.load(con, Set.of(19721, 19700, 5, 6));
        assertEquals(3, stored.size());
        OrderBook a = stored.get(19721).book();
        assertEquals(List.of(90, 80, 70), a.buyPrices());
        assertEquals(List.of(120L, 150L, 155L), a.buyCumulative());
        assertEquals(List.of(10L, 260L), a.sellCumulative());
        assertTrue(stored.get(19721).fresh());
        assertTrue(stored.get(5).book().noListings());
        assertFalse(stored.get(19700).book().noListings());
    }

    @Test
    void freshnessFlipsAtTheTenMinuteBoundary() throws Exception {
        Instant t = Instant.parse("2026-01-01T12:00:00Z");
        OrderBookRepository.upsert(con, List.of(OrderBook.none(1)), Timestamp.from(t));
        assertTrue(OrderBookRepository.load(con, Set.of(1), t.plusSeconds(600)).get(1).fresh());
        assertFalse(OrderBookRepository.load(con, Set.of(1), t.plusSeconds(601)).get(1).fresh());
    }

    @Test
    void onlyMissingOrStaleIdsAreFetchedSoOverlappingRequestsFetchEachItemOnce() throws Exception {
        List<List<Integer>> calls = new ArrayList<>();
        OrderBookSync.upstream = (batch, d) -> {
            calls.add(List.copyOf(batch));
            return json("[" + batch.stream().map(i -> listing(i, 10)).collect(Collectors.joining(",")) + "]");
        };
        OrderBookSync.syncOrderBooks(Set.of(1, 2));
        OrderBookSync.syncOrderBooks(Set.of(2, 3));
        age(1, "11 minutes");
        OrderBookSync.syncOrderBooks(Set.of(1, 2, 3));

        assertEquals(List.of(List.of(1, 2), List.of(3), List.of(1)), calls);
    }

    private static OrderBookSync.ListingsUpstream answering(String body, boolean partial) {
        return new OrderBookSync.ListingsUpstream() {
            @Override public JsonNode fetchBatch(List<Integer> batch, api.TaskDeadline d) throws Exception {
                return json(body);
            }

            @Override public api.tp.TpListingsApi.Answer fetchAnswer(List<Integer> batch, api.TaskDeadline d)
                    throws Exception {
                return new api.tp.TpListingsApi.Answer(json(body), partial);
            }
        };
    }

    /** Upstream answering 206 without id 2 first, then {@code followUp} for the retry call. */
    private static OrderBookSync.ListingsUpstream partialThen(String followUp, boolean followUpPartial,
                                                              List<List<Integer>> calls) {
        return new OrderBookSync.ListingsUpstream() {
            @Override public JsonNode fetchBatch(List<Integer> batch, api.TaskDeadline d) { throw new AssertionError(); }

            @Override public api.tp.TpListingsApi.Answer fetchAnswer(List<Integer> batch, api.TaskDeadline d) {
                calls.add(List.copyOf(batch));
                return calls.size() == 1
                        ? new api.tp.TpListingsApi.Answer(json("[" + listing(1, 10) + "]"), true)
                        : new api.tp.TpListingsApi.Answer(json(followUp), followUpPartial);
            }
        };
    }

    private void storeAndAge(int... ids) throws Exception {
        OrderBookSync.upstream = answering("[" + listing(1, 10) + "," + listing(2, 10) + "]", false);
        OrderBookSync.syncOrderBooks(Set.of(1, 2));
        for (int id : ids) age(id, "30 minutes");
    }

    @Test
    void partialAnswerThenFollowUpReturningTheBookStoresIt() throws Exception {
        storeAndAge(1, 2);
        List<List<Integer>> calls = new ArrayList<>();
        OrderBookSync.upstream = partialThen("[" + listing(2, 20) + "]", false, calls);
        OrderBookSync.syncOrderBooks(Set.of(1, 2));

        assertEquals(List.of(List.of(1, 2), List.of(2)), calls);
        Map<Integer, OrderBook.Stored> stored = OrderBookRepository.load(con, Set.of(1, 2));
        assertTrue(stored.get(2).fresh());
        assertFalse(stored.get(2).book().noListings());
        assertEquals(20, stored.get(2).book().buyPrices().get(0));
    }

    @Test
    void partialAnswerTwiceDeletesTheStoredRowSoItIsMissing() throws Exception {
        storeAndAge(2);
        List<List<Integer>> calls = new ArrayList<>();
        OrderBookSync.upstream = partialThen("[]", true, calls);
        OrderBookSync.syncOrderBooks(Set.of(1, 2));

        assertEquals(List.of(List.of(2), List.of(2)), calls);
        assertEquals(Set.of(1), OrderBookRepository.load(con, Set.of(1, 2)).keySet());
        assertEquals(Set.of(2), OrderBookRepository.staleOrMissing(con, Set.of(1, 2)));
    }

    @Test
    void partialAnswerThenCompleteAnswerWithoutTheIdStoresNoListings() throws Exception {
        storeAndAge(2);
        List<List<Integer>> calls = new ArrayList<>();
        OrderBookSync.upstream = partialThen("[]", false, calls);
        OrderBookSync.syncOrderBooks(Set.of(1, 2));

        assertTrue(OrderBookRepository.load(con, Set.of(2)).get(2).book().noListings());
    }

    @Test
    void followUpCallsAreChunksOfTwentyAndHonourTheDeadline() throws Exception {
        List<Integer> ids = new ArrayList<>();
        for (int i = 1; i <= 45; i++) ids.add(i);
        List<Integer> sizes = new ArrayList<>();
        OrderBookSync.upstream = new OrderBookSync.ListingsUpstream() {
            @Override public JsonNode fetchBatch(List<Integer> batch, api.TaskDeadline d) { throw new AssertionError(); }

            @Override public api.tp.TpListingsApi.Answer fetchAnswer(List<Integer> batch, api.TaskDeadline d) {
                sizes.add(batch.size());
                return new api.tp.TpListingsApi.Answer(json("[]"), true);
            }
        };
        OrderBookSync.syncOrderBooks(ids);
        assertEquals(List.of(45, 20, 20, 5), sizes);
    }

    @Test
    void partialAnswerMissingAnUnstoredIdStoresNothingSoItStaysMissing() throws Exception {
        OrderBookSync.upstream = answering("[" + listing(1, 10) + "]", true);
        OrderBookSync.syncOrderBooks(Set.of(1, 2));

        assertEquals(Set.of(1), OrderBookRepository.load(con, Set.of(1, 2)).keySet());
        assertEquals(Set.of(2), OrderBookRepository.staleOrMissing(con, Set.of(1, 2)));
    }

    @Test
    void staleNoListingsBookIsRequestedAgainAndHealed() throws Exception {
        OrderBookSync.upstream = answering("[]", false);
        OrderBookSync.syncOrderBooks(Set.of(7));
        assertTrue(OrderBookRepository.load(con, Set.of(7)).get(7).book().noListings());
        age(7, "11 minutes");

        List<List<Integer>> calls = new ArrayList<>();
        OrderBookSync.upstream = (batch, d) -> { calls.add(List.copyOf(batch)); return json("[" + listing(7, 10) + "]"); };
        OrderBookSync.syncOrderBooks(Set.of(7));

        assertEquals(List.of(List.of(7)), calls);
        assertFalse(OrderBookRepository.load(con, Set.of(7)).get(7).book().noListings());
    }

    @Test
    void completeAnswerMissingAnIdStillStoresNoListings() throws Exception {
        OrderBookSync.upstream = answering("[" + listing(1, 10) + "]", false);
        OrderBookSync.syncOrderBooks(Set.of(1, 2));
        assertTrue(OrderBookRepository.load(con, Set.of(2)).get(2).book().noListings());
    }

    @Test
    void fetchesInBatchesOfAtMostTwoHundred() throws Exception {
        List<Integer> sizes = java.util.Collections.synchronizedList(new ArrayList<>());
        OrderBookSync.upstream = (batch, d) -> { sizes.add(batch.size()); return json("[]"); };
        OrderBookSync.syncOrderBooks(IntStream.rangeClosed(1, 450).boxed().toList());
        // batches are fetched concurrently, so their order is no longer a contract
        assertEquals(List.of(50, 200, 200), sizes.stream().sorted().toList());
        assertEquals(450, OrderBookRepository.load(con, IntStream.rangeClosed(1, 450).boxed().collect(Collectors.toSet())).size());
    }

    @Test
    void failedBatchKeepsExistingRowsAndEarlierBatchesStay() throws Exception {
        OrderBookSync.upstream = (batch, d) -> json("[" + listing(1, 10) + "]");
        OrderBookSync.syncOrderBooks(Set.of(1));
        age(1, "30 minutes");
        Instant before = OrderBookRepository.load(con, Set.of(1)).get(1).fetchedAt();

        OrderBookSync.upstream = (batch, d) -> {
            if (batch.get(0) == 201) {
                // the second batch fails only after the first one is committed (batches finish in any order)
                long until = System.currentTimeMillis() + 10_000;
                while (System.currentTimeMillis() < until && OrderBookRepository.load(con, Set.of(1)).get(1).book().buyPrices().get(0) != 99) {
                    Thread.sleep(10);
                }
                throw new java.io.IOException("HTTP 503");
            }
            return json("[" + batch.stream().map(i -> listing(i, 99)).collect(Collectors.joining(",")) + "]");
        };
        List<Integer> ids = IntStream.rangeClosed(1, 250).boxed().toList();
        assertThrows(java.io.IOException.class, () -> OrderBookSync.syncOrderBooks(ids));

        Map<Integer, OrderBook.Stored> after = OrderBookRepository.load(con, Set.of(1, 201));
        assertEquals(List.of(99), after.get(1).book().buyPrices(), "first batch committed");
        assertFalse(after.containsKey(201), "failed second batch stored nothing");

        // a failure on the very first batch leaves a stale row exactly as it was
        age(1, "30 minutes");
        Instant stale = OrderBookRepository.load(con, Set.of(1)).get(1).fetchedAt();
        OrderBookSync.upstream = (batch, d) -> { throw new java.io.IOException("HTTP 503"); };
        assertThrows(java.io.IOException.class, () -> OrderBookSync.syncOrderBooks(Set.of(1)));
        OrderBook.Stored kept = OrderBookRepository.load(con, Set.of(1)).get(1);
        assertEquals(stale, kept.fetchedAt());
        assertEquals(List.of(99), kept.book().buyPrices());
        assertNotEquals(before, kept.fetchedAt());
    }

    @Test
    void coverageReportsFreshStaleMissingAndChangesVersionWhenABookChanges() throws Exception {
        OrderBookSync.upstream = (batch, d) -> json("[" + batch.stream().map(i -> listing(i, 10)).collect(Collectors.joining(",")) + "]");
        OrderBookSync.syncOrderBooks(Set.of(1, 2));
        age(2, "11 minutes");
        var reader = new CalculationInputVersions.DatabaseOrderBookCoverageReader();

        CalculationFreshness.PriceCoverage c = reader.read(con, Set.of(1, 2, 3));
        assertEquals(3, c.requiredItems());
        assertEquals(1, c.freshItems());
        assertEquals(1, c.staleItems());
        assertEquals(1, c.missingItems());
        assertFalse(c.covered());

        OrderBookSync.syncOrderBooks(Set.of(2, 3));
        CalculationFreshness.PriceCoverage covered = reader.read(con, Set.of(1, 2, 3));
        assertTrue(covered.covered());
        assertNotEquals(c.quoteVersion(), covered.quoteVersion());
        assertEquals(covered.quoteVersion(), reader.read(con, Set.of(1, 2, 3)).quoteVersion());
    }
}
