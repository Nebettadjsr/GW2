package sync;

import api.tp.TpPriceApi;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import repo.Db;
import repo.EnvConfig;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Failure and edge paths of {@link TpSync} (isolated schema, fake upstream). Expected behavior comes from the
 * Javadoc of TpSync: batches commit one at a time so a later failure leaves earlier batches; the full-catalog run
 * fails on an empty catalog and on a 200 that omits ids; the tradeable-id refresh replaces the table exactly with
 * the upstream list, or leaves it untouched when nothing changed or the item metadata step fails.
 */
class TpSyncFailureAndCatalogTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    private final String schema = "test_tp_fail_" + UUID.randomUUID().toString().replace("-", "");
    private final PublicArrayFetcher originalItemFetcher = ItemSync.fetcher;
    private Connection admin;

    @BeforeEach
    void setUp() throws Exception {
        admin = DriverManager.getConnection(EnvConfig.require("DATABASE_URL"),
                EnvConfig.require("DATABASE_USER"), EnvConfig.require("DATABASE_PASSWORD"));
        try (Statement st = admin.createStatement()) { st.execute("CREATE SCHEMA " + schema); }
        admin.setSchema(schema);
        Flyway.configure().dataSource(EnvConfig.require("DATABASE_URL"), EnvConfig.require("DATABASE_USER"),
                        EnvConfig.require("DATABASE_PASSWORD"))
                .schemas(schema).defaultSchema(schema).locations("classpath:db/migration").load().migrate();
        System.setProperty(Db.TEST_SCHEMA_PROPERTY, schema);
    }

    @AfterEach
    void tearDown() throws Exception {
        TpSync.upstream = new TpSync.TpUpstream() {
            public TpPriceApi.BatchResult fetchBatch(List<Integer> b) throws Exception { return TpPriceApi.fetchBatch(b); }
            public JsonNode fetchSingle(int id) throws Exception { return TpPriceApi.fetchSingle(id); }
            public Set<Integer> fetchAllTradeableItemIds() throws Exception { return TpPriceApi.fetchAllTradeableItemIds(); }
        };
        ItemSync.fetcher = originalItemFetcher;
        System.clearProperty(Db.TEST_SCHEMA_PROPERTY);
        try (Statement st = admin.createStatement()) { st.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE"); }
        finally { admin.close(); }
    }

    private void exec(String sql) throws Exception { try (Statement st = admin.createStatement()) { st.execute(sql); } }

    private String scalar(String sql) throws Exception {
        try (Statement st = admin.createStatement(); ResultSet rs = st.executeQuery(sql)) { return rs.next() ? rs.getString(1) : null; }
    }

    private static JsonNode json(String s) {
        try { return JSON.readTree(s); } catch (Exception e) { throw new AssertionError(e); }
    }

    private static String quote(int id) {
        return "{\"id\":" + id + ",\"buys\":{\"quantity\":1,\"unit_price\":5},\"sells\":{\"quantity\":2,\"unit_price\":9}}";
    }

    /** Upstream answering 200 with a quote per requested id, except that the batch with ascending number {@code failOn} (2 or more) throws once an earlier batch is committed. */
    private TpSync.TpUpstream answering(int failOn, AtomicInteger calls, Set<Integer> tradeable) {
        return new TpSync.TpUpstream() {
            public TpPriceApi.BatchResult fetchBatch(List<Integer> b) throws Exception {
                calls.incrementAndGet();
                if (failOn > 1 && b.get(0) == (failOn - 1) * SyncConstants.HTTP_IDS_BATCH + 1) {
                    awaitCommittedRows();
                    throw new java.io.IOException("HTTP 503");
                }
                StringBuilder arr = new StringBuilder("[");
                Set<Integer> ret = new HashSet<>();
                for (int id : b) { if (!ret.isEmpty()) arr.append(','); arr.append(quote(id)); ret.add(id); }
                return new TpPriceApi.BatchResult(200, json(arr.append(']').toString()), ret);
            }
            public JsonNode fetchSingle(int id) { return null; }
            public Set<Integer> fetchAllTradeableItemIds() throws Exception {
                if (tradeable == null) throw new java.io.IOException("HTTP 503");
                return tradeable;
            }
        };
    }

    /** Batches finish in any order: the failing later batch waits until an earlier one is committed. */
    private void awaitCommittedRows() throws Exception {
        long until = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < until && "0".equals(scalar("SELECT count(*) FROM tp_prices"))) Thread.sleep(10);
    }

    @Test
    void emptyIdSetFetchesNothingAndWritesNothing() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        TpSync.upstream = answering(-1, calls, Set.of());
        TpSync.syncTpPrices(Set.of());
        assertEquals(0, calls.get());
        assertEquals("0", scalar("SELECT count(*) FROM tp_prices"));
    }

    @Test
    void laterBatchFailureKeepsEarlierCommittedBatchAndPropagates() throws Exception {
        Set<Integer> ids = new HashSet<>();
        for (int i = 1; i <= SyncConstants.HTTP_IDS_BATCH + 5; i++) ids.add(i);
        TpSync.upstream = answering(2, new AtomicInteger(), Set.of());
        assertThrows(java.io.IOException.class, () -> TpSync.syncTpPrices(ids));
        // ids are processed ascending in batches: the first batch is committed, the failed second is absent
        assertEquals(String.valueOf(SyncConstants.HTTP_IDS_BATCH), scalar("SELECT count(*) FROM tp_prices"));
        assertEquals("0", scalar("SELECT count(*) FROM tp_prices WHERE item_id > " + SyncConstants.HTTP_IDS_BATCH));
    }

    @Test
    void fullCatalogRunFailsOnEmptyCatalogWithoutFetchingOrWriting() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        TpSync.upstream = answering(-1, calls, Set.of());
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> TpSync.syncAllTradeablePrices(api.TaskDeadline.start()));
        assertTrue(ex.getMessage().contains("empty"));
        assertEquals(0, calls.get());
        assertEquals("0", scalar("SELECT count(*) FROM tp_prices"));
    }

    @Test
    void fullCatalogRunThatOmitsARequestedIdFailsAndPublishesNothing() throws Exception {
        exec("INSERT INTO tp_tradeable_items (item_id) VALUES (1),(2)");
        TpSync.upstream = new TpSync.TpUpstream() {
            public TpPriceApi.BatchResult fetchBatch(List<Integer> b) {
                return new TpPriceApi.BatchResult(200, json("[" + quote(1) + "]"), Set.of(1));
            }
            public JsonNode fetchSingle(int id) { return null; }
            public Set<Integer> fetchAllTradeableItemIds() { return Set.of(); }
        };
        assertThrows(IllegalStateException.class, () -> TpSync.syncAllTradeablePrices(api.TaskDeadline.start()));
        assertEquals("0", scalar("SELECT count(*) FROM tp_prices"));
    }

    @Test
    void globalSelectionsWithNothingRelevantFetchNothing() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        TpSync.upstream = answering(-1, calls, Set.of());
        TpSync.syncTpPricesForDiscovery();
        TpSync.syncTpPricesForProfit();
        new TradingPostPriceRefreshGateway().syncTpPricesForDiscovery();
        new TradingPostPriceRefreshGateway().syncTpPricesForProfit();
        assertEquals(0, calls.get());
        assertEquals("0", scalar("SELECT count(*) FROM tp_prices"));
    }

    @Test
    void tradeableListUnchangedReturnsFalseAndLeavesTableAlone() throws Exception {
        exec("INSERT INTO tp_tradeable_items (item_id, fetched_at) VALUES (1,'2000-01-01'),(2,'2000-01-01')");
        TpSync.upstream = answering(-1, new AtomicInteger(), Set.of(1, 2));
        assertFalse(new GlobalDataRefreshGateway().syncTpTradeableItems());
        assertEquals("2", scalar("SELECT count(*) FROM tp_tradeable_items WHERE fetched_at < '2001-01-01'"));
    }

    @Test
    void tradeableListChangeReplacesTableExactlyAndSyncsOnlyAddedItems() throws Exception {
        exec("INSERT INTO tp_tradeable_items (item_id) VALUES (1),(2)");
        List<String> urls = new ArrayList<>();
        ItemSync.fetcher = url -> {
            urls.add(url);
            return json("[{\"id\":3,\"name\":\"Three\",\"type\":\"Trophy\",\"rarity\":\"Fine\",\"vendor_value\":1}]");
        };
        TpSync.upstream = answering(-1, new AtomicInteger(), Set.of(2, 3));
        assertTrue(TpSync.syncTpTradeableItems());
        assertEquals("2,3", scalar("SELECT string_agg(item_id::text, ',' ORDER BY item_id) FROM tp_tradeable_items"));
        assertEquals(1, urls.size());
        assertTrue(urls.get(0).endsWith("ids=3"), urls.get(0));
        assertEquals("Three", scalar("SELECT name FROM items WHERE item_id = 3"));
    }

    @Test
    void tradeableListWithOnlyRemovalsDoesNotFetchItems() throws Exception {
        exec("INSERT INTO tp_tradeable_items (item_id) VALUES (1),(2)");
        ItemSync.fetcher = url -> { throw new AssertionError("no item may be fetched for a removal-only change"); };
        TpSync.upstream = answering(-1, new AtomicInteger(), Set.of(2));
        assertTrue(TpSync.syncTpTradeableItems());
        assertEquals("2", scalar("SELECT string_agg(item_id::text, ',') FROM tp_tradeable_items"));
    }

    @Test
    void upstreamIdListFailureKeepsPreviousTableAndPropagates() throws Exception {
        exec("INSERT INTO tp_tradeable_items (item_id) VALUES (1),(2)");
        TpSync.upstream = answering(-1, new AtomicInteger(), null);
        assertThrows(java.io.IOException.class, TpSync::syncTpTradeableItems);
        assertEquals("1,2", scalar("SELECT string_agg(item_id::text, ',' ORDER BY item_id) FROM tp_tradeable_items"));
    }

    @Test
    void itemMetadataFailureForAddedIdsKeepsPreviousTable() throws Exception {
        exec("INSERT INTO tp_tradeable_items (item_id) VALUES (1)");
        ItemSync.fetcher = url -> { throw new java.io.IOException("HTTP 500"); };
        TpSync.upstream = answering(-1, new AtomicInteger(), Set.of(1, 9));
        assertThrows(java.io.IOException.class, TpSync::syncTpTradeableItems);
        assertEquals("1", scalar("SELECT string_agg(item_id::text, ',') FROM tp_tradeable_items"));
    }
}
