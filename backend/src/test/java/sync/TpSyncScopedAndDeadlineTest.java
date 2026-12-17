package sync;

import api.TaskDeadline;
import api.tp.TpPriceApi;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import model.AccountScope;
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
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The scoped, explicit-id, Forge and deadline variants of {@link TpSync} (isolated schema, fake Trading Post and
 * item upstreams). Expected behavior comes from the Javadoc of TpSync and of the collectors: a scoped Profit run
 * fetches only the stale or missing quotes of tradeable items of recipes that account knows; a Discovery run only
 * those of recipes the account has NOT unlocked; the ids variant fetches exactly the stale tradeable ids it was
 * given; the Forge variant adds the Forge ids and completes item metadata as best effort; an expired deadline
 * stops the run, and a batch is either committed completely or not at all.
 */
class TpSyncScopedAndDeadlineTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String ACCOUNT_A = "20000000-0000-0000-0000-00000000000a";
    private static final String ACCOUNT_B = "20000000-0000-0000-0000-00000000000b";

    private final String schema = "test_tp_scoped_" + UUID.randomUUID().toString().replace("-", "");
    private final List<List<Integer>> fetchedBatches = java.util.Collections.synchronizedList(new ArrayList<>());
    private final List<List<Integer>> metadataBatches = new ArrayList<>();
    private final PublicArrayFetcher originalItemFetcher = ItemSync.fetcher;
    private final IconSync.ItemMetadataSource originalSource = IconSync.liveSource;
    private Connection admin;

    @BeforeEach
    void setUp() throws Exception {
        admin = DriverManager.getConnection(EnvConfig.require("DATABASE_URL"),
                EnvConfig.require("DATABASE_USER"), EnvConfig.require("DATABASE_PASSWORD"));
        exec("CREATE SCHEMA " + schema);
        admin.setSchema(schema);
        Flyway.configure().dataSource(EnvConfig.require("DATABASE_URL"), EnvConfig.require("DATABASE_USER"),
                        EnvConfig.require("DATABASE_PASSWORD"))
                .schemas(schema).defaultSchema(schema).locations("classpath:db/migration").load().migrate();
        System.setProperty(Db.TEST_SCHEMA_PROPERTY, schema);
        TpSync.upstream = answering(null);
        IconSync.liveSource = ids -> {
            metadataBatches.add(new ArrayList<>(new TreeSet<>(ids)));
            var out = JSON.createArrayNode();
            for (int id : ids) {
                out.add(JSON.createObjectNode().put("id", id).put("name", "Item " + id).put("type", "Trophy")
                        .put("rarity", "Fine").put("vendor_value", 1));
            }
            return out;
        };
    }

    @AfterEach
    void tearDown() throws Exception {
        TpSync.upstream = new TpSync.TpUpstream() {
            public TpPriceApi.BatchResult fetchBatch(List<Integer> b) throws Exception { return TpPriceApi.fetchBatch(b); }
            public JsonNode fetchSingle(int id) throws Exception { return TpPriceApi.fetchSingle(id); }
            public Set<Integer> fetchAllTradeableItemIds() throws Exception { return TpPriceApi.fetchAllTradeableItemIds(); }
        };
        IconSync.liveSource = originalSource;
        System.clearProperty(Db.TEST_SCHEMA_PROPERTY);
        try { exec("DROP SCHEMA IF EXISTS " + schema + " CASCADE"); } finally { admin.close(); }
    }

    private void exec(String sql) throws Exception { try (Statement st = admin.createStatement()) { st.execute(sql); } }

    private Set<Integer> priced() throws Exception {
        Set<Integer> out = new TreeSet<>();
        try (Statement st = admin.createStatement(); ResultSet rs = st.executeQuery("SELECT item_id FROM tp_prices")) {
            while (rs.next()) out.add(rs.getInt(1));
        }
        return out;
    }

    private Set<Integer> fetchedIds() {
        Set<Integer> out = new TreeSet<>();
        fetchedBatches.forEach(out::addAll);
        return out;
    }

    private static JsonNode json(String s) {
        try { return JSON.readTree(s); } catch (Exception e) { throw new AssertionError(e); }
    }

    /** 200 with a quote per requested id; {@code onFetch} runs at the start of every batch fetch. */
    private TpSync.TpUpstream answering(Runnable onFetch) {
        return new TpSync.TpUpstream() {
            public TpPriceApi.BatchResult fetchBatch(List<Integer> b) {
                if (onFetch != null) onFetch.run();
                fetchedBatches.add(new ArrayList<>(b));
                StringBuilder arr = new StringBuilder("[");
                Set<Integer> ret = new HashSet<>();
                for (int id : b) {
                    if (!ret.isEmpty()) arr.append(',');
                    arr.append("{\"id\":").append(id)
                            .append(",\"buys\":{\"quantity\":1,\"unit_price\":5},\"sells\":{\"quantity\":2,\"unit_price\":9}}");
                    ret.add(id);
                }
                return new TpPriceApi.BatchResult(200, json(arr.append(']').toString()), ret);
            }
            public JsonNode fetchSingle(int id) { return null; }
            public Set<Integer> fetchAllTradeableItemIds() { return Set.of(); }
        };
    }

    /**
     * Account A knows recipe 1 (items 10, 11), account B knows recipe 2 (items 20, 21), nobody knows recipe 3
     * (items 30, 31). Every one of those items is tradeable and unquoted; item 12 is a non-tradeable ingredient of
     * recipe 1; items 40 and 41 are Forge ids, 40 tradeable.
     */
    private void seedCatalog() throws Exception {
        exec("INSERT INTO account_registry (account_id) VALUES ('" + ACCOUNT_A + "'), ('" + ACCOUNT_B + "')");
        exec("INSERT INTO items (item_id) SELECT g FROM generate_series(1, 60) g");
        exec("INSERT INTO account_recipes (account_id, recipe_id) VALUES ('" + ACCOUNT_A + "', 1), ('" + ACCOUNT_B + "', 2)");
        exec("INSERT INTO recipes (recipe_id, output_item_id) VALUES (1, 10), (2, 20), (3, 30)");
        exec("INSERT INTO recipe_ingredients (recipe_id, item_id) VALUES (1, 11), (1, 12), (2, 21), (3, 31)");
        exec("INSERT INTO tp_tradeable_items (item_id) VALUES (10),(11),(20),(21),(30),(31),(40)");
    }

    @Test
    void scopedProfitRefreshFetchesOnlyTheAccountsOwnStaleTradeableItems() throws Exception {
        seedCatalog();
        TpSync.syncTpPricesForProfit(AccountScope.of(ACCOUNT_A));
        assertEquals(Set.of(10, 11), priced(), "recipe 1 output and tradeable ingredient; not 12, not B's or nobody's");
        assertEquals(Set.of(10, 11), fetchedIds());
        assertTrue(metadataBatches.isEmpty(), "the plain scoped variant does no metadata completion");
    }

    @Test
    void scopedProfitRefreshDoesNotRefetchAFreshQuote() throws Exception {
        seedCatalog();
        exec("INSERT INTO tp_prices (item_id, buy_quantity, buy_unit_price, sell_quantity, sell_unit_price, fetched_at)"
                + " VALUES (10, 7, 7, 7, 7, now())");
        TpSync.syncTpPricesForProfit(AccountScope.of(ACCOUNT_A));
        assertEquals(Set.of(11), fetchedIds());
        assertEquals(Set.of(10, 11), priced());
    }

    @Test
    void scopedDiscoveryRefreshFetchesOnlyRecipesTheAccountHasNotUnlocked() throws Exception {
        seedCatalog();
        TpSync.syncTpPricesForDiscovery(AccountScope.of(ACCOUNT_A));
        assertEquals(Set.of(20, 21, 30, 31), priced(), "A has not unlocked recipes 2 and 3; recipe 1 is excluded");
        assertEquals(Set.of(20, 21, 30, 31), fetchedIds());
    }

    @Test
    void forgeVariantFetchesAccountItemsPlusTradeableForgeIdsAndCompletesNoMetadata() throws Exception {
        seedCatalog();
        TpSync.syncTpPricesForProfit(AccountScope.of(ACCOUNT_A), new HashSet<>(List.of(40, 41, -5)));
        assertEquals(Set.of(10, 11, 40), priced(), "41 is not tradeable and -5 is not an item id");
        assertTrue(metadataBatches.isEmpty(), "the Forge reads item data from the catalogue: no metadata completion");
        try (Statement st = admin.createStatement();
             ResultSet rs = st.executeQuery("SELECT name FROM items WHERE item_id = 41")) {
            assertTrue(rs.next());
            assertNull(rs.getString(1), "the items row stays as it was; nothing was completed");
        }
    }

    @Test
    void forgeMetadataFailureNeverBlocksThePriceRefresh() throws Exception {
        seedCatalog();
        IconSync.liveSource = ids -> { throw new java.io.IOException("HTTP 503"); };
        TpSync.syncTpPricesForProfit(AccountScope.of(ACCOUNT_A), Set.of(40));
        assertEquals(Set.of(10, 11, 40), priced());
    }

    @Test
    void idsVariantFetchesExactlyTheStaleTradeableRequestedIds() throws Exception {
        seedCatalog();
        exec("INSERT INTO tp_prices (item_id, buy_quantity, buy_unit_price, sell_quantity, sell_unit_price, fetched_at)"
                + " VALUES (11, 7, 7, 7, 7, now())");
        TpSync.syncTpPricesForIds(Set.of(10, 11, 12, 20));
        assertEquals(Set.of(10, 20), fetchedIds(), "11 is fresh, 12 is not tradeable, 21/30/31 were not requested");
        assertEquals(Set.of(10, 11, 20), priced());
        assertTrue(metadataBatches.isEmpty(), "price refresh admission for the Forge does no metadata completion");
    }

    @Test
    void idsVariantWithNothingStaleFetchesNothing() throws Exception {
        seedCatalog();
        TpSync.syncTpPricesForIds(Set.of(12, 99));
        assertTrue(fetchedBatches.isEmpty());
        assertTrue(priced().isEmpty());
    }

    // ---- deadline -------------------------------------------------------------------------------------------

    /** A deadline that reads as expired once {@code expired} is set, or after {@code reads} clock reads. */
    private static TaskDeadline deadline(AtomicBoolean expired, long maxReads) {
        AtomicLong reads = new AtomicLong();
        long budget = Duration.ofHours(1).toNanos();
        // the constructor reads the clock once to fix the deadline; that read must see "not yet expired"
        AtomicBoolean constructed = new AtomicBoolean();
        return TaskDeadline.after(Duration.ofHours(1), () -> {
            if (!constructed.getAndSet(true)) return 0L;
            return (expired.get() || reads.incrementAndGet() > maxReads) ? 2 * budget : 0L;
        });
    }

    private static Set<Integer> idRange(int count) {
        Set<Integer> ids = new HashSet<>();
        for (int i = 1; i <= count; i++) ids.add(i);
        return ids;
    }

    @Test
    void deadlineExpiringWhileFetchingTheSecondBatchKeepsTheFirstBatchAndPublishesNothingElse() throws Exception {
        int batch = SyncConstants.HTTP_IDS_BATCH;
        AtomicBoolean expired = new AtomicBoolean();
        AtomicInteger fetches = new AtomicInteger();
        // Both batches are fetched concurrently: the second fetch to start waits until the first batch is
        // committed, then expires the deadline.
        TpSync.upstream = answering(() -> {
            if (fetches.incrementAndGet() != 2) return;
            try {
                long until = System.currentTimeMillis() + 10_000;
                while (System.currentTimeMillis() < until && priced().isEmpty()) Thread.sleep(10);
            } catch (Exception e) { throw new AssertionError(e); }
            expired.set(true);
        });
        assertThrows(TaskDeadline.ExceededException.class,
                () -> TpSync.syncTpPrices(idRange(2 * batch), deadline(expired, Long.MAX_VALUE)));
        assertEquals(batch, priced().size(), "first batch committed whole; the expired second batch wrote no row");
        assertEquals(2, fetchedBatches.size(), "the run stopped: no third fetch");
    }

    @Test
    void deadlineAlreadyExpiredStopsBeforeAnyFetchOrWrite() throws Exception {
        AtomicBoolean expired = new AtomicBoolean(true);
        assertThrows(TaskDeadline.ExceededException.class,
                () -> TpSync.syncTpPrices(idRange(3), deadline(expired, Long.MAX_VALUE)));
        assertTrue(fetchedBatches.isEmpty());
        assertTrue(priced().isEmpty());
    }

    @Test
    void anExpiryAtAnyCheckpointLeavesOnlyWholeBatchesAndStopsTheRun() throws Exception {
        int batch = SyncConstants.HTTP_IDS_BATCH;
        boolean sawFullRun = false;
        boolean sawPartialRun = false;
        for (long reads = 0; reads < 60 && !sawFullRun; reads++) {
            exec("TRUNCATE tp_prices");
            fetchedBatches.clear();
            boolean threw = false;
            try {
                TpSync.syncTpPrices(idRange(2 * batch), deadline(new AtomicBoolean(), reads));
            } catch (TaskDeadline.ExceededException expected) {
                threw = true;
            } catch (java.sql.SQLException expected) {
                // expiry seen by the database: SET LOCAL statement_timeout cancels the in-flight upsert (documented bound)
                assertTrue(String.valueOf(expected.getMessage()).contains("statement timeout")
                        || String.valueOf(expected.getNextException()).contains("statement timeout"), expected.toString());
                threw = true;
            }
            int rows = priced().size();
            assertTrue(rows == 0 || rows == batch || rows == 2 * batch, "half-written batch after " + reads + " reads: " + rows);
            if (!threw) {
                assertEquals(2 * batch, rows);
                sawFullRun = true;
            } else if (rows == batch) {
                sawPartialRun = true;
                assertTrue(fetchedBatches.size() <= 2, "the run stopped after at most the second fetch");
            }
        }
        assertTrue(sawFullRun, "a generous enough clock lets the run finish");
        assertTrue(sawPartialRun, "some checkpoint expires between the two commits");
    }

    @Test
    void fullCatalogRunWithExpiredDeadlinePublishesNothing() throws Exception {
        exec("INSERT INTO items (item_id) VALUES (1),(2)");
        exec("INSERT INTO tp_tradeable_items (item_id) VALUES (1),(2)");
        AtomicBoolean expired = new AtomicBoolean(true);
        assertThrows(TaskDeadline.ExceededException.class,
                () -> TpSync.syncAllTradeablePrices(deadline(expired, Long.MAX_VALUE)));
        assertTrue(fetchedBatches.isEmpty());
        assertTrue(priced().isEmpty());
    }

    @Test
    void fullCatalogRunExpiringDuringTheFetchPublishesNothing() throws Exception {
        exec("INSERT INTO items (item_id) VALUES (1),(2)");
        exec("INSERT INTO tp_tradeable_items (item_id) VALUES (1),(2)");
        AtomicBoolean expired = new AtomicBoolean();
        TpSync.upstream = answering(() -> expired.set(true));
        assertThrows(TaskDeadline.ExceededException.class,
                () -> TpSync.syncAllTradeablePrices(deadline(expired, Long.MAX_VALUE)));
        assertEquals(1, fetchedBatches.size());
        assertTrue(priced().isEmpty(), "the fetched but unpublished quotes were not written");
    }

    @Test
    void fullCatalogRunWithTimeLeftPublishesEveryTradeableItem() throws Exception {
        exec("INSERT INTO items (item_id) VALUES (1),(2)");
        exec("INSERT INTO tp_tradeable_items (item_id) VALUES (1),(2)");
        TpSync.syncAllTradeablePrices(deadline(new AtomicBoolean(), Long.MAX_VALUE));
        assertEquals(Set.of(1, 2), priced());
        assertEquals(Collections.singletonList(List.of(1, 2)), fetchedBatches);
    }

    // ---- batch response variants ----------------------------------------------------------------------------

    private static String quote(int id) {
        return "{\"id\":" + id + ",\"buys\":{\"quantity\":3,\"unit_price\":11},\"sells\":{\"quantity\":4,\"unit_price\":13}}";
    }

    /** Upstream answering every batch with a fixed status/array and every single with {@code single(id)}. */
    private static TpSync.TpUpstream scripted(int status, String array, Set<Integer> returned,
                                              java.util.function.IntFunction<String> single) {
        return new TpSync.TpUpstream() {
            public TpPriceApi.BatchResult fetchBatch(List<Integer> b) {
                return new TpPriceApi.BatchResult(status, array == null ? null : json(array), returned);
            }
            public JsonNode fetchSingle(int id) {
                String body = single.apply(id);
                return body == null ? null : json(body);
            }
            public Set<Integer> fetchAllTradeableItemIds() { return Set.of(); }
        };
    }

    private void seedTradeable(int... ids) throws Exception {
        for (int id : ids) {
            exec("INSERT INTO items (item_id) VALUES (" + id + ")");
            exec("INSERT INTO tp_tradeable_items (item_id) VALUES (" + id + ")");
        }
    }

    @Test
    void ordinaryRunSkipsABatchElementWithoutAnIdAndStoresTheRest() throws Exception {
        TpSync.upstream = scripted(200, "[{\"buys\":null}," + quote(1) + "]", Set.of(1), id -> null);
        TpSync.syncTpPrices(Set.of(1));
        assertEquals(Set.of(1), priced());
    }

    @Test
    void ordinaryRunStoresSingleQuotesAfterABatch404AndSkipsAnUnidentifiableSingle() throws Exception {
        TpSync.upstream = scripted(404, null, Set.of(), id -> id == 1 ? quote(1) : "{\"buys\":null}");
        TpSync.syncTpPrices(Set.of(1, 2));
        assertEquals(Set.of(1), priced(), "item 2's single had no id, so no row can be attributed to it");
    }

    @Test
    void ordinaryRunFetchesTheMissingIdOfAPartialBatchAndStoresItsSingleQuote() throws Exception {
        TpSync.upstream = scripted(206, "[" + quote(1) + "]", Set.of(1), id -> quote(id));
        TpSync.syncTpPrices(Set.of(1, 2));
        assertEquals(Set.of(1, 2), priced());
    }

    @Test
    void ordinaryRunSkipsAnUnidentifiableSingleOfAPartialBatch() throws Exception {
        TpSync.upstream = scripted(206, "[" + quote(1) + "]", Set.of(1), id -> "{}");
        TpSync.syncTpPrices(Set.of(1, 2));
        assertEquals(Set.of(1), priced());
    }

    @Test
    void upsertIgnoresNullQuotesInTheList() throws Exception {
        List<util.TpPrice> quotes = new ArrayList<>();
        quotes.add(null);
        quotes.add(util.TpPrice.noData(5));
        try (Connection con = Db.open()) {
            TpSync.upsertTpPrices(con, quotes, new java.sql.Timestamp(System.currentTimeMillis()));
        }
        assertEquals(Set.of(5), priced());
    }

    private void assertFullCatalogRejectsAndPublishesNothing(TpSync.TpUpstream up, String messagePart) throws Exception {
        seedTradeable(1, 2);
        TpSync.upstream = up;
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> TpSync.syncAllTradeablePrices(TaskDeadline.NONE));
        assertTrue(ex.getMessage().contains(messagePart), ex.getMessage());
        assertTrue(priced().isEmpty(), "a rejected batch publishes nothing");
    }

    @Test
    void fullCatalogRunRejectsABatchWithoutAnArray() throws Exception {
        assertFullCatalogRejectsAndPublishesNothing(scripted(200, null, Set.of(), id -> null), "not an array");
    }

    @Test
    void fullCatalogRunRejectsABatchThatIsNotAnArray() throws Exception {
        assertFullCatalogRejectsAndPublishesNothing(scripted(200, quote(1), Set.of(1), id -> null), "not an array");
    }

    @Test
    void fullCatalogRunRejectsAnIdThatWasNotRequested() throws Exception {
        assertFullCatalogRejectsAndPublishesNothing(
                scripted(200, "[" + quote(1) + "," + quote(9) + "]", Set.of(1, 9), id -> null), "unexpected id");
    }

    @Test
    void fullCatalogRunRejectsADuplicateId() throws Exception {
        assertFullCatalogRejectsAndPublishesNothing(
                scripted(200, "[" + quote(1) + "," + quote(1) + "]", Set.of(1), id -> null), "duplicate id");
    }

    @Test
    void fullCatalogRunRejectsASingleQuoteForADifferentId() throws Exception {
        assertFullCatalogRejectsAndPublishesNothing(
                scripted(206, "[" + quote(1) + "]", Set.of(1), id -> quote(9)), "different id");
    }

    @Test
    void fullCatalogRunResolvesTheMissingIdOfAPartialBatchByItsSingleQuote() throws Exception {
        seedTradeable(1, 2);
        TpSync.upstream = scripted(206, "[" + quote(1) + "]", Set.of(1), id -> quote(id));
        TpSync.syncAllTradeablePrices(TaskDeadline.NONE);
        assertEquals(Set.of(1, 2), priced());
    }

    @Test
    void tradeableCatalogLargerThanOneWriteChunkIsStoredCompletely() throws Exception {
        Set<Integer> ids = idRange(2001);
        TpSync.upstream = new TpSync.TpUpstream() {
            public TpPriceApi.BatchResult fetchBatch(List<Integer> b) { throw new AssertionError("no price fetch"); }
            public JsonNode fetchSingle(int id) { return null; }
            public Set<Integer> fetchAllTradeableItemIds() { return ids; }
        };
        ItemSync.fetcher = url -> {
            var out = JSON.createArrayNode();
            for (String part : url.substring(url.indexOf("ids=") + 4).split(",")) {
                out.add(JSON.createObjectNode().put("id", Integer.parseInt(part)).put("name", "N").put("type", "Trophy")
                        .put("rarity", "Fine").put("vendor_value", 1));
            }
            return out;
        };
        try {
            assertTrue(TpSync.syncTpTradeableItems());
        } finally {
            ItemSync.fetcher = originalItemFetcher;
        }
        try (Statement st = admin.createStatement(); ResultSet rs = st.executeQuery("SELECT count(*) FROM tp_tradeable_items")) {
            assertTrue(rs.next());
            assertEquals(2001, rs.getInt(1));
        }
    }
}
