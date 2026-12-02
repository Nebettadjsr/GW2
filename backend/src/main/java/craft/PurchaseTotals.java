package craft;

import java.util.HashMap;
import java.util.Map;

/**
 * Primitive accumulation of one plan's purchases (bought units per item, vendor units and vendor cash per item).
 * It replaces the boxed {@code HashMap} merges that ran once per accepted craft. The boxed maps the public result
 * types expose are built on demand by inserting keys in first-seen order, so they iterate exactly as the maps the
 * old per-craft merging produced (a HashMap's iteration order depends only on its keys and their insertion order).
 */
final class PurchaseTotals {

    private final IntIntMap bought = new IntIntMap();
    private int[] boughtOrder = new int[8];
    private int boughtCount;

    private final IntIntMap vendorUnits = new IntIntMap();
    private final IntIntMap vendorCash = new IntIntMap();
    private int[] vendorOrder = new int[8];
    private int vendorCount;

    private Map<Integer, Integer> boughtView;
    private Map<Integer, int[]> vendorView;

    void addBought(int itemId, int units) {
        if (!bought.containsKey(itemId)) {
            if (boughtCount == boughtOrder.length) boughtOrder = java.util.Arrays.copyOf(boughtOrder, boughtCount * 2);
            boughtOrder[boughtCount++] = itemId;
        }
        bought.put(itemId, bought.get(itemId, 0) + units);
        boughtView = null;
    }

    void addVendor(int itemId, int units, int cash) {
        if (!vendorUnits.containsKey(itemId)) {
            if (vendorCount == vendorOrder.length) vendorOrder = java.util.Arrays.copyOf(vendorOrder, vendorCount * 2);
            vendorOrder[vendorCount++] = itemId;
        }
        vendorUnits.put(itemId, Math.addExact(vendorUnits.get(itemId, 0), units));
        vendorCash.put(itemId, Math.addExact(vendorCash.get(itemId, 0), cash));
        vendorView = null;
    }

    /** Boxed view of the bought units; rebuilt only after a change. */
    Map<Integer, Integer> boughtMap() {
        if (boughtView == null) {
            Map<Integer, Integer> out = new HashMap<>();
            for (int i = 0; i < boughtCount; i++) out.put(boughtOrder[i], bought.get(boughtOrder[i], 0));
            boughtView = out;
        }
        return boughtView;
    }

    /** Boxed view of vendor units ([0]) and cash ([1]); rebuilt only after a change. */
    Map<Integer, int[]> vendorMap() {
        if (vendorView == null) {
            Map<Integer, int[]> out = new HashMap<>();
            for (int i = 0; i < vendorCount; i++) {
                int id = vendorOrder[i];
                out.put(id, new int[] {vendorUnits.get(id, 0), vendorCash.get(id, 0)});
            }
            vendorView = out;
        }
        return vendorView;
    }
}
