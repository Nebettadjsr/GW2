package domain.tp;

import java.util.List;

/**
 * One item's Trading Post order book in cumulative form, in API order: buy levels highest price first, sell levels
 * lowest price first. {@code cumulative} holds, per level, the quantity available up to and including that level.
 * {@code noListings} marks an item the API returned no listings for; both sides are then empty.
 */
public record OrderBook(int itemId, List<Long> buyCumulative, List<Integer> buyPrices,
                        List<Long> sellCumulative, List<Integer> sellPrices, boolean noListings) {

    public OrderBook {
        if (buyPrices.size() != buyCumulative.size() || sellPrices.size() != sellCumulative.size()) {
            throw new IllegalArgumentException("price and cumulative quantity counts differ for item " + itemId);
        }
        buyCumulative = List.copyOf(buyCumulative);
        buyPrices = List.copyOf(buyPrices);
        sellCumulative = List.copyOf(sellCumulative);
        sellPrices = List.copyOf(sellPrices);
    }

    public static OrderBook none(int itemId) {
        return new OrderBook(itemId, List.of(), List.of(), List.of(), List.of(), true);
    }

    /** A stored order book with its observation time and the ten-minute verdict at read time. */
    public record Stored(OrderBook book, java.time.Instant fetchedAt, boolean fresh) { }
}
