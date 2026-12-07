package application;

import craft.MysticForgeCatalog;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class ForgeCatalogItemsTest {
    private static final MysticForgeCatalog CATALOG = new MysticForgeCatalog(List.of(), Map.of(),
            new MysticForgeCatalog.Coverage(0, 0, 0, 0, Map.of()), "src", "lic", "ok",
            Map.of(106941, new MysticForgeCatalog.CatalogItem(null, null, null, null, null, null, "WIKI"),
                    107022, new MysticForgeCatalog.CatalogItem("Endless Summer", "https://i/x.png", "Legendary", "Trinket", "Ring", "Light", "API")));

    @Test
    void carriesNameIconRarityTypeAndSubtypeFromTheCatalogue() {
        var item = ForgeCatalogItems.infos(CATALOG, Set.of(107022)).get(107022);
        assertEquals("Endless Summer", item.name);
        assertEquals("https://i/x.png", item.iconUrl);
        assertEquals("Legendary", item.rarity);
        assertEquals("Trinket", item.type);
        assertEquals("Ring", item.subtype);
    }

    @Test
    void anItemWithNullFieldsIsKeptWithNullFieldsAndAnUnlistedIdIsAbsent() {
        var infos = ForgeCatalogItems.infos(CATALOG, Set.of(106941, 999));
        var item = infos.get(106941);
        assertNotNull(item);
        assertNull(item.name);
        assertNull(item.iconUrl);
        assertNull(item.rarity);
        assertNull(item.type);
        assertNull(item.subtype);
        assertFalse(infos.containsKey(999));
    }

    @Test
    void idsTheCatalogueDoesNotListFallBackToTheStoredItemsAndCatalogueEntriesWin() throws Exception {
        var stored = new java.util.HashMap<Integer, repo.ItemRepository.ItemInfo>();
        stored.put(46738, new repo.ItemRepository.ItemInfo(46738, "Deldrimor Steel Ingot", null));
        stored.put(107022, new repo.ItemRepository.ItemInfo(107022, "Stored Name", null));
        var requested = new java.util.ArrayList<Set<Integer>>();
        var infos = ForgeCatalogItems.infos(CATALOG, Set.of(107022, 46738), ids -> {
            requested.add(ids);
            var out = new java.util.HashMap<>(stored);
            out.keySet().retainAll(ids);
            return out;
        });
        assertEquals("Deldrimor Steel Ingot", infos.get(46738).name);
        assertEquals("Endless Summer", infos.get(107022).name);
        assertEquals(List.of(Set.of(46738)), requested, "only the unlisted id is read");
    }
}
