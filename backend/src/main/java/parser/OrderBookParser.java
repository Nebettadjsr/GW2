package parser;

import com.fasterxml.jackson.databind.JsonNode;
import domain.tp.OrderBook;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Parses a {@code /v2/commerce/listings} array into cumulative {@link OrderBook}s. */
public final class OrderBookParser {
    private OrderBookParser() {}

    /** Parses one {@code {id, buys, sells}} element; null for an element without an id. */
    public static OrderBook parse(JsonNode node) {
        if (node == null || !node.hasNonNull("id")) return null;
        int id = node.get("id").asInt();
        List<Integer> buyPrices = new ArrayList<>();
        List<Long> buyCum = new ArrayList<>();
        List<Integer> sellPrices = new ArrayList<>();
        List<Long> sellCum = new ArrayList<>();
        cumulate(node.get("buys"), buyPrices, buyCum);
        cumulate(node.get("sells"), sellPrices, sellCum);
        boolean empty = buyPrices.isEmpty() && sellPrices.isEmpty();
        return new OrderBook(id, buyCum, buyPrices, sellCum, sellPrices, empty);
    }

    /**
     * Books for every requested id: an id absent from {@code array} is stored as "no listings".
     * Ids in the array that were not requested are ignored.
     */
    public static Map<Integer, OrderBook> parseBatch(JsonNode array, Iterable<Integer> requested) {
        return parseBatch(array, requested, false);
    }

    /**
     * As {@link #parseBatch(JsonNode, Iterable)}; with {@code partial} (an HTTP 206 answer) an absent id is
     * not proof of "no listings", so it is left out of the result and its stored book stays untouched.
     */
    public static Map<Integer, OrderBook> parseBatch(JsonNode array, Iterable<Integer> requested, boolean partial) {
        Map<Integer, OrderBook> parsed = new HashMap<>();
        if (array != null) {
            for (JsonNode n : array) {
                OrderBook book = parse(n);
                if (book != null) parsed.put(book.itemId(), book);
            }
        }
        Map<Integer, OrderBook> out = new HashMap<>();
        for (Integer id : requested) {
            OrderBook book = parsed.get(id);
            if (book != null) out.put(id, book);
            else if (!partial) out.put(id, OrderBook.none(id));
        }
        return out;
    }

    private static void cumulate(JsonNode levels, List<Integer> prices, List<Long> cumulative) {
        if (levels == null || !levels.isArray()) return;
        long running = 0;
        for (JsonNode level : levels) {
            running += level.path("quantity").asLong();
            prices.add(level.path("unit_price").asInt());
            cumulative.add(running);
        }
    }
}
