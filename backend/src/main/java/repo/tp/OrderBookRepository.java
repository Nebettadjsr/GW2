package repo.tp;

import domain.tp.OrderBook;
import domain.tp.TpPriceFreshness;

import java.sql.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** The shared {@code tp_order_books} table: one cumulative order book per item, reused for ten minutes. */
public final class OrderBookRepository {

    private OrderBookRepository() {}

    /** Reads the stored books of {@code itemIds} on {@code con}; items never stored are absent from the result. */
    public static Map<Integer, OrderBook.Stored> load(Connection con, Set<Integer> itemIds, Instant now) throws SQLException {
        Map<Integer, OrderBook.Stored> out = new HashMap<>();
        if (itemIds.isEmpty()) return out;
        try (PreparedStatement ps = con.prepareStatement("""
                SELECT item_id, buy_prices, buy_cumulative, sell_prices, sell_cumulative, no_listings, fetched_at
                FROM tp_order_books WHERE item_id = ANY(?)
                """)) {
            ps.setArray(1, con.createArrayOf("integer", itemIds.toArray()));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int id = rs.getInt(1);
                    OrderBook book = new OrderBook(id, longs(rs.getArray(3)), ints(rs.getArray(2)),
                            longs(rs.getArray(5)), ints(rs.getArray(4)), rs.getBoolean(6));
                    Instant fetchedAt = rs.getTimestamp(7).toInstant();
                    out.put(id, new OrderBook.Stored(book, fetchedAt, TpPriceFreshness.isFresh(fetchedAt, now)));
                }
            }
        }
        return out;
    }

    /** Reads the stored books of {@code itemIds} on a connection of its own. */
    public static Map<Integer, OrderBook.Stored> loadStandalone(Set<Integer> itemIds, Instant now) throws SQLException {
        try (Connection con = repo.Db.open()) {
            return load(con, itemIds, now);
        }
    }

    public static Map<Integer, OrderBook.Stored> load(Connection con, Set<Integer> itemIds) throws SQLException {
        return load(con, itemIds, Instant.now());
    }

    /**
     * Ids among the positive {@code itemIds} with no stored book or one older than the ten-minute policy, judged
     * by the database clock exactly like the quote refresh.
     */
    public static Set<Integer> staleOrMissing(Connection con, Collection<Integer> itemIds) throws SQLException {
        Set<Integer> out = new TreeSet<>();
        Set<Integer> positive = new TreeSet<>();
        for (Integer id : itemIds) if (id != null && id > 0) positive.add(id);
        if (positive.isEmpty()) return out;
        try (PreparedStatement ps = con.prepareStatement("""
                SELECT i.item_id FROM unnest(?::int[]) AS i(item_id)
                LEFT JOIN tp_order_books b ON b.item_id = i.item_id
                WHERE b.item_id IS NULL OR b.fetched_at < (now() - interval '"""
                + TpPriceFreshness.TTL.toMinutes() + " minutes')")) {
            ps.setArray(1, con.createArrayOf("integer", positive.toArray()));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(rs.getInt(1));
            }
        }
        return out;
    }

    /**
     * Publishes {@code books} observed at {@code fetchedAt}. Monotonic per item: an older observation never
     * replaces a newer one (as for quotes), so overlapping runs cannot move a row backwards.
     */
    public static void upsert(Connection con, Collection<OrderBook> books, Timestamp fetchedAt) throws SQLException {
        if (books.isEmpty()) return;
        try (PreparedStatement ps = con.prepareStatement("""
                INSERT INTO tp_order_books
                    (item_id, buy_prices, buy_cumulative, sell_prices, sell_cumulative, no_listings, fetched_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (item_id) DO UPDATE SET
                    buy_prices = EXCLUDED.buy_prices, buy_cumulative = EXCLUDED.buy_cumulative,
                    sell_prices = EXCLUDED.sell_prices, sell_cumulative = EXCLUDED.sell_cumulative,
                    no_listings = EXCLUDED.no_listings, fetched_at = EXCLUDED.fetched_at
                WHERE tp_order_books.fetched_at <= EXCLUDED.fetched_at
                """)) {
            for (OrderBook b : books) {
                ps.setInt(1, b.itemId());
                ps.setArray(2, con.createArrayOf("integer", b.buyPrices().toArray()));
                ps.setArray(3, con.createArrayOf("bigint", b.buyCumulative().toArray()));
                ps.setArray(4, con.createArrayOf("integer", b.sellPrices().toArray()));
                ps.setArray(5, con.createArrayOf("bigint", b.sellCumulative().toArray()));
                ps.setBoolean(6, b.noListings());
                ps.setTimestamp(7, fetchedAt);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    /** Deletes the stored books of {@code itemIds}, so they read as missing and are fetched again. */
    public static void delete(Connection con, Collection<Integer> itemIds) throws SQLException {
        if (itemIds.isEmpty()) return;
        try (PreparedStatement ps = con.prepareStatement("DELETE FROM tp_order_books WHERE item_id = ANY(?)")) {
            ps.setArray(1, con.createArrayOf("integer", itemIds.toArray()));
            ps.executeUpdate();
        }
    }

    /** Counts and a content digest ({@code version}) over the books of the positive ids; see the coverage reader. */
    public record Coverage(int requiredItems, int freshItems, int staleItems, int missingItems,
                           Instant oldestFetchedAt, Instant newestFetchedAt, String version) { }

    public static Coverage coverage(Connection con, Collection<Integer> itemIds) throws SQLException {
        Set<Integer> ids = new TreeSet<>();
        for (Integer id : itemIds) if (id != null && id > 0) ids.add(id);
        if (ids.isEmpty()) return new Coverage(0, 0, 0, 0, null, null, null);
        long ttl = TpPriceFreshness.TTL.toMinutes();
        try (PreparedStatement ps = con.prepareStatement("""
                SELECT COUNT(*) FILTER (WHERE b.item_id IS NOT NULL AND b.fetched_at >= now() - interval '%d minutes'),
                       COUNT(*) FILTER (WHERE b.item_id IS NOT NULL AND b.fetched_at <  now() - interval '%d minutes'),
                       COUNT(*) FILTER (WHERE b.item_id IS NULL),
                       MIN(b.fetched_at), MAX(b.fetched_at),
                       md5(string_agg(i.item_id || ':' || COALESCE(b.fetched_at::text, '-') || ':' || COALESCE(b.buy_prices::text, '')
                           || COALESCE(b.buy_cumulative::text, '') || COALESCE(b.sell_prices::text, '')
                           || COALESCE(b.sell_cumulative::text, '') || COALESCE(b.no_listings::text, ''),
                           ',' ORDER BY i.item_id))
                FROM unnest(?::int[]) AS i(item_id)
                LEFT JOIN tp_order_books b ON b.item_id = i.item_id
                """.formatted(ttl, ttl))) {
            ps.setArray(1, con.createArrayOf("integer", ids.toArray()));
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                Timestamp oldest = rs.getTimestamp(4);
                Timestamp newest = rs.getTimestamp(5);
                return new Coverage(ids.size(), rs.getInt(1), rs.getInt(2), rs.getInt(3),
                        oldest == null ? null : oldest.toInstant(), newest == null ? null : newest.toInstant(),
                        rs.getString(6));
            }
        }
    }

    private static List<Integer> ints(Array array) throws SQLException {
        List<Integer> out = new ArrayList<>();
        if (array == null) return out;
        for (Object o : (Object[]) array.getArray()) out.add(((Number) o).intValue());
        return out;
    }

    private static List<Long> longs(Array array) throws SQLException {
        List<Long> out = new ArrayList<>();
        if (array == null) return out;
        for (Object o : (Object[]) array.getArray()) out.add(((Number) o).longValue());
        return out;
    }
}
