package application;

import craft.MysticForgeCatalog;
import repo.ItemRepository;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * The one place the Mystic Forge reads item data: name, icon, rarity, type and subtype come from the bundled
 * catalogue item table, never from the items table or a live GW2 API call. Unknown fields stay null.
 */
public final class ForgeCatalogItems {
    private ForgeCatalogItems() { }

    /** Reads stored item rows for ids the catalogue does not list (a database read, never a live API call). */
    @FunctionalInterface
    public interface StoredItems<E extends Exception> {
        Map<Integer, ItemRepository.ItemInfo> load(Set<Integer> itemIds) throws E;
    }

    /**
     * Catalogue entries first; ids the catalogue does not list (nested ordinary crafting items) fall back to a read
     * of the items table that the regular catalogue sync fills.
     */
    public static <E extends Exception> Map<Integer, ItemRepository.ItemInfo> infos(
            MysticForgeCatalog catalog, Set<Integer> itemIds, StoredItems<E> stored) throws E {
        Map<Integer, ItemRepository.ItemInfo> out = infos(catalog, itemIds);
        Set<Integer> missing = new java.util.HashSet<>(itemIds);
        missing.removeAll(out.keySet());
        if (!missing.isEmpty()) out.putAll(stored.load(missing));
        return out;
    }

    /** Item info for each requested id the catalogue lists; ids it does not list are absent. */
    public static Map<Integer, ItemRepository.ItemInfo> infos(MysticForgeCatalog catalog, Set<Integer> itemIds) {
        Map<Integer, ItemRepository.ItemInfo> out = new HashMap<>();
        for (int id : itemIds) {
            MysticForgeCatalog.CatalogItem item = catalog.items().get(id);
            if (item == null) continue;
            out.put(id, new ItemRepository.ItemInfo(id, item.name(), item.icon(), 0, item.type(), item.subtype(),
                    item.rarity(), item.weightClass(), null, item.level(), item.stats()));
        }
        return out;
    }
}
