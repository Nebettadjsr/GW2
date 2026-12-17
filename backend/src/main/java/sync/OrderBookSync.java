package sync;

import api.BatchUtils;
import api.TaskDeadline;
import api.tp.TpListingsApi;
import com.fasterxml.jackson.databind.JsonNode;
import domain.tp.OrderBook;
import parser.OrderBookParser;
import repo.Db;
import repo.tp.OrderBookRepository;

import java.sql.Connection;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Order-book refresh: fetches {@code /v2/commerce/listings} for the requested ids that are missing or older than
 * ten minutes, in batches of at most 200, one committed batch at a time. A failed batch leaves every stored row
 * untouched (earlier committed batches stay) and the failure propagates like a quote refresh failure.
 */
public final class OrderBookSync {

    /** Size of the follow-up calls for ids a 206 answer left out. */
    static final int RETRY_CHUNK = 20;

    private OrderBookSync() {}

    /** Test seam: the listings upstream. */
    @FunctionalInterface
    interface ListingsUpstream {
        JsonNode fetchBatch(List<Integer> batch, TaskDeadline deadline) throws Exception;

        /** The answer with its partial (206) flag; seams that only supply an array are never partial. */
        default TpListingsApi.Answer fetchAnswer(List<Integer> batch, TaskDeadline deadline) throws Exception {
            return new TpListingsApi.Answer(fetchBatch(batch, deadline), false);
        }
    }

    static volatile ListingsUpstream upstream = new ListingsUpstream() {
        @Override public JsonNode fetchBatch(List<Integer> batch, TaskDeadline deadline) throws Exception {
            return TpListingsApi.fetchBatch(batch, deadline);
        }

        @Override public TpListingsApi.Answer fetchAnswer(List<Integer> batch, TaskDeadline deadline) throws Exception {
            return TpListingsApi.fetchAnswer(batch, deadline);
        }
    };

    /** @return the number of items fetched (those that were missing or stale when the pass started) */
    public static int syncOrderBooks(Collection<Integer> requested) throws Exception {
        return syncOrderBooks(requested, TaskDeadline.NONE);
    }

    static int syncOrderBooks(Collection<Integer> requested, TaskDeadline deadline) throws Exception {
        Set<Integer> due;
        try (Connection con = Db.open()) {
            due = OrderBookRepository.staleOrMissing(con, requested);
        }
        List<Integer> ids = new ArrayList<>(new TreeSet<>(due));
        if (ids.isEmpty()) return 0;

        try (Connection con = Db.open()) {
            con.setAutoCommit(false);
            ConcurrentBatches.run(BatchUtils.chunk(ids, TpListingsApi.MAX_IDS_PER_CALL), deadline,
                    (batch, observed) -> fetchBatch(batch, deadline),
                    (batch, fetched, observed) -> {
                        try {
                            OrderBookRepository.upsert(con, fetched.books().values(), observed);
                            OrderBookRepository.delete(con, fetched.gone());
                            con.commit();
                        } catch (Exception ex) {
                            con.rollback();
                            throw ex;
                        }
                    });
        }
        return ids.size();
    }

    private record Fetched(Map<Integer, OrderBook> books, List<Integer> gone) {}

    private static Fetched fetchBatch(List<Integer> batch, TaskDeadline deadline) throws Exception {
        TpListingsApi.Answer answer = upstream.fetchAnswer(batch, deadline);
        Map<Integer, OrderBook> books = new HashMap<>(
                OrderBookParser.parseBatch(answer.array(), batch, answer.partial()));
        List<Integer> gone = new ArrayList<>();
        if (answer.partial()) resolveAbsent(batch, books, gone, deadline);
        return new Fetched(books, gone);
    }

    /**
     * After a 206 the ids missing from {@code books} are fetched again in their own calls of at most
     * {@link #RETRY_CHUNK} ids (same deadline and 429 retry). Present or confirmed absent by a complete answer
     * goes into {@code books}; absent again from a 206 goes into {@code gone}: its stored row must not stay.
     */
    private static void resolveAbsent(List<Integer> batch, Map<Integer, OrderBook> books, List<Integer> gone,
                                      TaskDeadline deadline) throws Exception {
        List<Integer> absent = new ArrayList<>();
        for (Integer id : batch) if (!books.containsKey(id)) absent.add(id);
        for (List<Integer> chunk : BatchUtils.chunk(absent, RETRY_CHUNK)) {
            deadline.check();
            TpListingsApi.Answer retry = upstream.fetchAnswer(chunk, deadline);
            Map<Integer, OrderBook> parsed = OrderBookParser.parseBatch(retry.array(), chunk, retry.partial());
            books.putAll(parsed);
            for (Integer id : chunk) if (!parsed.containsKey(id)) gone.add(id);
        }
    }
}
