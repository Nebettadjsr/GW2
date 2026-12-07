package web;

import craft.MysticForgeCatalog;
import repo.ItemRepository;

import java.util.HashMap;
import java.util.Map;

/** Builds catalogues that carry an item table, since the Forge reads item data only from the catalogue. */
final class ForgeTestCatalogs {
    private ForgeTestCatalogs() { }

    static MysticForgeCatalog withItems(MysticForgeCatalog base, Map<Integer, ItemRepository.ItemInfo> info) {
        Map<Integer, MysticForgeCatalog.CatalogItem> items = new HashMap<>();
        info.forEach((id, i) -> items.put(id, new MysticForgeCatalog.CatalogItem(i.name, i.iconUrl, i.rarity, i.type,
                i.subtype, "API")));
        return new MysticForgeCatalog(base.recipes(), Map.of(), base.coverage(), base.source(), base.license(),
                base.status(), items);
    }
}
