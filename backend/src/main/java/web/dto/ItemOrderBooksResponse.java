package web.dto;

import java.util.List;

/**
 * Stored Trading Post order books of the requested items (DOMAIN_SPEC.md 20.1). {@code state} is {@code READY}
 * (listings present), {@code EMPTY} (the item has no listings) or {@code MISSING} (not stored yet; a refresh was
 * requested and the levels are empty). {@code fresh} is false for a stored book older than ten minutes: its
 * levels are still returned while a refresh runs.
 */
public record ItemOrderBooksResponse(List<Book> books) {
    public record Book(int itemId, String state, boolean fresh, List<Level> sells, List<Level> buys) { }

    /** One price level: the unit price and the cumulative quantity at this price or better. */
    public record Level(int unitPrice, long cumulativeQuantity) { }
}
