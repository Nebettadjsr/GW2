package sync;

import api.TaskDeadline;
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
import java.sql.Timestamp;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bounded concurrency of the Trading Post batch fetches (price sync and order-book sync) against an isolated schema:
 * at most {@link ConcurrentBatches#CONCURRENCY} batches in flight, every batch fetched and stored once, a failure or
 * an expired deadline stops the run without leaving a thread behind, and publication stays monotonic when batches are
 * written out of order.
 */
class TradingPostConcurrencyTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int BATCHES = 8;
    private static final int BATCH = SyncConstants.HTTP_IDS_BATCH;

    @FunctionalInterface
    interface Hook { void onFetch(List<Integer> batch) throws Exception; }

    /** One of the two syncs under test, wired to a fake upstream that runs the hook for every batch fetch. */
    private interface Scenario {
        void install(Hook hook);
        void sync(Set<Integer> ids, TaskDeadline deadline) throws Exception;
        String table();
    }

    private final String schema = "test_tp_conc_" + UUID.randomUUID().toString().replace("-", "");
    private final Scenario prices = new Scenario() {
        public void install(Hook hook) {
            TpSync.upstream = new TpSync.TpUpstream() {
                public TpPriceApi.BatchResult fetchBatch(List<Integer> b) throws Exception {
                    hook.onFetch(b);
                    return new TpPriceApi.BatchResult(200, json(array(b, TradingPostConcurrencyTest::quote)), new HashSet<>(b));
                }
                public JsonNode fetchSingle(int id) { throw new AssertionError(); }
                public Set<Integer> fetchAllTradeableItemIds() { throw new AssertionError(); }
            };
        }
        public void sync(Set<Integer> ids, TaskDeadline deadline) throws Exception { TpSync.syncTpPrices(ids, deadline); }
        public String table() { return "tp_prices"; }
    };
    private final Scenario books = new Scenario() {
        public void install(Hook hook) {
            OrderBookSync.upstream = (b, d) -> {
                hook.onFetch(b);
                return json(array(b, TradingPostConcurrencyTest::listing));
            };
        }
        public void sync(Set<Integer> ids, TaskDeadline deadline) throws Exception { OrderBookSync.syncOrderBooks(ids, deadline); }
        public String table() { return "tp_order_books"; }
    };
    private final TpSync.TpUpstream originalPrices = TpSync.upstream;
    private final OrderBookSync.ListingsUpstream originalBooks = OrderBookSync.upstream;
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
    }

    @AfterEach
    void tearDown() throws Exception {
        TpSync.upstream = originalPrices;
        OrderBookSync.upstream = originalBooks;
        System.clearProperty(Db.TEST_SCHEMA_PROPERTY);
        try (Statement st = admin.createStatement()) { st.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE"); }
        finally { admin.close(); }
    }

    private void exec(String sql) throws Exception { try (Statement st = admin.createStatement()) { st.execute(sql); } }

    private int count(String table) throws Exception {
        try (Statement st = admin.createStatement(); ResultSet rs = st.executeQuery("SELECT count(*) FROM " + table)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private static JsonNode json(String s) {
        try { return JSON.readTree(s); } catch (Exception e) { throw new AssertionError(e); }
    }

    private static String quote(int id) {
        return "{\"id\":" + id + ",\"buys\":{\"quantity\":1,\"unit_price\":5},\"sells\":{\"quantity\":2,\"unit_price\":9}}";
    }

    private static String listing(int id) {
        return "{\"id\":" + id + ",\"buys\":[{\"listings\":1,\"unit_price\":5,\"quantity\":4}],"
                + "\"sells\":[{\"listings\":1,\"unit_price\":6,\"quantity\":6}]}";
    }

    private static String array(List<Integer> ids, java.util.function.IntFunction<String> element) {
        return ids.stream().map(i -> element.apply(i)).collect(Collectors.joining(",", "[", "]"));
    }

    private static Set<Integer> ids(int batches) {
        return IntStream.rangeClosed(1, batches * BATCH).boxed().collect(Collectors.toSet());
    }

    private void awaitRows(String table) throws Exception {
        long until = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < until && count(table) == 0) Thread.sleep(10);
    }

    private static TaskDeadline expiring(AtomicBoolean expired) {
        long budget = Duration.ofHours(1).toNanos();
        AtomicBoolean constructed = new AtomicBoolean();
        return TaskDeadline.after(Duration.ofHours(1), () -> !constructed.getAndSet(true) ? 0L : expired.get() ? 2 * budget : 0L);
    }

    private void atMostFourInFlightAndEveryBatchStoredOnce(Scenario s) throws Exception {
        AtomicInteger inFlight = new AtomicInteger();
        AtomicInteger maxInFlight = new AtomicInteger();
        CountDownLatch firstFour = new CountDownLatch(ConcurrentBatches.CONCURRENCY);
        List<Integer> fetched = Collections.synchronizedList(new ArrayList<>());
        s.install(batch -> {
            maxInFlight.accumulateAndGet(inFlight.incrementAndGet(), Math::max);
            fetched.addAll(batch);
            // the first four fetches block until all four are in flight at once
            firstFour.countDown();
            assertTrue(firstFour.await(10, TimeUnit.SECONDS), "four batches were never in flight together");
            Thread.sleep(20);
            inFlight.decrementAndGet();
        });

        s.sync(ids(BATCHES), TaskDeadline.NONE);

        assertEquals(ConcurrentBatches.CONCURRENCY, maxInFlight.get());
        assertEquals(BATCHES * BATCH, fetched.size());
        assertEquals(ids(BATCHES), new HashSet<>(fetched), "every id fetched, none twice");
        assertEquals(BATCHES * BATCH, count(s.table()), "every batch stored");
    }

    @Test
    void atMostFourPriceBatchesAreInFlightAndEveryBatchIsStoredOnce() throws Exception {
        atMostFourInFlightAndEveryBatchStoredOnce(prices);
    }

    @Test
    void atMostFourOrderBookBatchesAreInFlightAndEveryBatchIsStoredOnce() throws Exception {
        atMostFourInFlightAndEveryBatchStoredOnce(books);
    }

    private void concurrentFetchesBeatTheSequentialTime(Scenario s) throws Exception {
        s.install(batch -> Thread.sleep(300));
        long start = System.nanoTime();
        s.sync(ids(BATCHES), TaskDeadline.NONE);
        long millis = Duration.ofNanos(System.nanoTime() - start).toMillis();
        // sequential would be 8 x 300 ms = 2400 ms; four at a time is about 600 ms plus database writes
        assertTrue(millis < 1500, "took " + millis + " ms");
        assertEquals(BATCHES * BATCH, count(s.table()));
    }

    @Test
    void priceBatchesAreFetchedFasterThanSequentially() throws Exception {
        concurrentFetchesBeatTheSequentialTime(prices);
    }

    @Test
    void orderBookBatchesAreFetchedFasterThanSequentially() throws Exception {
        concurrentFetchesBeatTheSequentialTime(books);
    }

    private void aFailingBatchFailsTheSyncKeepsCommittedBatchesAndLeavesNoThread(Scenario s) throws Exception {
        Set<Thread> workers = Collections.synchronizedSet(new HashSet<>());
        s.install(batch -> {
            workers.add(Thread.currentThread());
            if (batch.get(0) == 5 * BATCH + 1) {
                awaitRows(s.table()); // an earlier batch is committed before this one fails
                throw new java.io.IOException("HTTP 503");
            }
            Thread.sleep(batch.get(0) == 1 ? 0 : 200);
        });

        assertThrows(java.io.IOException.class, () -> s.sync(ids(BATCHES), TaskDeadline.NONE));

        int rows = count(s.table());
        assertTrue(rows > 0 && rows % BATCH == 0 && rows < BATCHES * BATCH, "whole earlier batches stay: " + rows);
        assertFalse(workers.isEmpty());
        assertTrue(workers.stream().noneMatch(Thread::isAlive), "no worker thread outlives the sync");
    }

    @Test
    void aFailingPriceBatchFailsTheSyncAndLeavesNoThread() throws Exception {
        aFailingBatchFailsTheSyncKeepsCommittedBatchesAndLeavesNoThread(prices);
    }

    @Test
    void aFailingOrderBookBatchFailsTheSyncAndLeavesNoThread() throws Exception {
        aFailingBatchFailsTheSyncKeepsCommittedBatchesAndLeavesNoThread(books);
    }

    private void anExpiredDeadlineStopsNewBatches(Scenario s) throws Exception {
        AtomicBoolean expired = new AtomicBoolean();
        AtomicInteger fetches = new AtomicInteger();
        Set<Thread> workers = Collections.synchronizedSet(new HashSet<>());
        s.install(batch -> {
            workers.add(Thread.currentThread());
            fetches.incrementAndGet();
            expired.set(true);
        });

        assertThrows(TaskDeadline.ExceededException.class, () -> s.sync(ids(BATCHES), expiring(expired)));

        assertTrue(fetches.get() <= ConcurrentBatches.CONCURRENCY, "no batch beyond the first four was scheduled: " + fetches);
        assertEquals(0, count(s.table()), "nothing is written after expiry");
        assertTrue(workers.stream().noneMatch(Thread::isAlive), "no worker thread outlives the sync");
    }

    @Test
    void anExpiredDeadlineStopsSchedulingPriceBatches() throws Exception {
        anExpiredDeadlineStopsNewBatches(prices);
    }

    @Test
    void anExpiredDeadlineStopsSchedulingOrderBookBatches() throws Exception {
        anExpiredDeadlineStopsNewBatches(books);
    }

    @Test
    void anOlderObservationWrittenAfterANewerOneDoesNotReplaceIt() throws Exception {
        Timestamp older = Timestamp.valueOf("2026-01-01 12:00:00");
        Timestamp newer = Timestamp.valueOf("2026-01-01 12:00:05");
        try (Connection con = Db.open()) {
            con.setAutoCommit(false);
            TpSync.upsertTpPrices(con, List.of(new util.TpPrice(7, 1L, 50, 2L, 90)), newer);
            TpSync.upsertTpPrices(con, List.of(new util.TpPrice(7, 1L, 10, 2L, 20)), older);
            con.commit();
        }
        try (Statement st = admin.createStatement();
             ResultSet rs = st.executeQuery("SELECT buy_unit_price, sell_unit_price, fetched_at FROM tp_prices WHERE item_id = 7")) {
            assertTrue(rs.next());
            assertEquals(50, rs.getInt(1));
            assertEquals(90, rs.getInt(2));
            assertEquals(newer, rs.getTimestamp(3));
        }

        try (Connection con = Db.open()) {
            con.setAutoCommit(false);
            repo.tp.OrderBookRepository.upsert(con, List.of(domain.tp.OrderBook.none(7)), newer);
            repo.tp.OrderBookRepository.upsert(con, List.of(domain.tp.OrderBook.none(7)), older);
            con.commit();
        }
        try (Statement st = admin.createStatement();
             ResultSet rs = st.executeQuery("SELECT fetched_at FROM tp_order_books WHERE item_id = 7")) {
            assertTrue(rs.next());
            assertEquals(newer, rs.getTimestamp(1));
        }
    }
}
