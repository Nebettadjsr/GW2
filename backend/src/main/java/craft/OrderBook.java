package craft;

import java.util.List;
import java.util.OptionalLong;

/**
 * The order book of one item (DOMAIN_SPEC.md 20.1): sell listings, lowest price first, and buy
 * orders, highest price first, each as a unit price with the cumulative quantity up to and including
 * that level. Pure domain data; the application layer maps its stored levels onto it.
 */
public record OrderBook(List<Level> sellLevels, List<Level> buyLevels) {

    /** One price level: the unit price and the cumulative quantity available at this price or better. */
    public record Level(int unitPrice, long cumulativeQuantity) { }

    public OrderBook {
        sellLevels = List.copyOf(sellLevels);
        buyLevels = List.copyOf(buyLevels);
    }

    /** Cost of buying {@code quantity} units across the sell listings; empty when they cannot cover it. */
    public OptionalLong buyCost(long quantity) {
        return depthSum(sellLevels, quantity);
    }

    /** Gross proceeds of selling {@code quantity} units into the buy orders; empty when they cannot absorb it. */
    public OptionalLong sellProceeds(long quantity) {
        return depthSum(buyLevels, quantity);
    }

    private static OptionalLong depthSum(List<Level> levels, long quantity) {
        if (quantity < 0) throw new IllegalArgumentException("quantity must not be negative: " + quantity);
        long sum = 0;
        long taken = 0;
        for (Level level : levels) {
            if (taken >= quantity) break;
            long upTo = Math.min(quantity, level.cumulativeQuantity());
            if (upTo > taken) {
                sum = Math.addExact(sum, Math.multiplyExact((long) level.unitPrice(), upTo - taken));
                taken = upTo;
            }
        }
        return taken >= quantity ? OptionalLong.of(sum) : OptionalLong.empty();
    }
}
