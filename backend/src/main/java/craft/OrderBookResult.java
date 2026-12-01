package craft;

import java.util.Set;

/**
 * The order-book outcome of one Crafting Profit row (DOMAIN_SPEC.md 20.1, AC-OB-9, AC-OB-10).
 *
 * @param state   whether the row is priced at depth ({@link State#APPLIED}), waits for a missing book
 *                ({@link State#LOADING}), could not be priced ({@link State#UNAVAILABLE}) or is outside AC-OB-1
 * @param plan    the depth plan, only for {@link State#APPLIED}
 * @param itemIds the items whose order books this row needs (empty for {@link State#NOT_NEEDED})
 * @param booksVersion a digest of the versions of exactly those books as the calculation read them (empty when
 *                no book was read): comparable between a table row and the detail of the same row, whichever other
 *                rows needed books
 */
public record OrderBookResult(State state, DepthPlan plan, Set<Integer> itemIds, String booksVersion) {

    public enum State { APPLIED, LOADING, UNAVAILABLE, NOT_NEEDED }

    public OrderBookResult {
        itemIds = Set.copyOf(itemIds);
        booksVersion = booksVersion == null ? "" : booksVersion;
    }

    public OrderBookResult(State state, DepthPlan plan, Set<Integer> itemIds) {
        this(state, plan, itemIds, "");
    }

    /** The same outcome stamped with the version of the books it was computed from. */
    public OrderBookResult withBooksVersion(String version) {
        return new OrderBookResult(state, plan, itemIds, version);
    }

    public static OrderBookResult applied(DepthPlan plan, Set<Integer> itemIds) {
        return new OrderBookResult(State.APPLIED, plan, itemIds);
    }

    public static OrderBookResult loading(Set<Integer> itemIds) {
        return new OrderBookResult(State.LOADING, null, itemIds);
    }

    public static OrderBookResult unavailable(Set<Integer> itemIds) {
        return new OrderBookResult(State.UNAVAILABLE, null, itemIds);
    }
}
