package craft;

import java.util.List;

/**
 * Owned sellable stock that candidate (a) leaves unused compared with candidate (b) (DOMAIN_SPEC.md section 22):
 * selling it and buying the intermediate instead is what makes (a) cheaper. Informational: its value is already part
 * of the profit.
 *
 * @param items       sorted by value, highest first
 * @param totalCopper sum of the items' values
 */
public record StockSale(List<Item> items, long totalCopper) {

    /** @param valueCopper the line total: quantity valued like "Own materials" (sell price of the selected sell mode, less the 15% fee) */
    public record Item(int itemId, int quantity, long valueCopper) { }

    public static final StockSale NONE = new StockSale(List.of(), 0);

    public StockSale {
        items = List.copyOf(items);
    }
}
