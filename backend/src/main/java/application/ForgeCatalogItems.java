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

    /** Item info for each requested id the catalogue lists; ids it does not list are absent. */
    public static Map<Integer, ItemRepository.ItemInfo> infos(MysticForgeCatalog catalog, Set<Integer> itemIds) {
        Map<Integer, ItemRepository.ItemInfo> out = new HashMap<>();
        for (int id : itemIds) {
            MysticForgeCatalog.CatalogItem item = catalog.items().get(id);
            if (item == null) continue;
            out.put(id, new ItemRepository.ItemInfo(id, item.name(), item.icon(), 0, item.type(), item.subtype(),
                    item.rarity(), item.weightClass()));
        }
        return out;
    }
}
