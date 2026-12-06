package web;

import application.CraftingProfitService;
import craft.ForgeProjectPlanner;
import craft.Ingredient;
import craft.MysticForgeCatalog;
import craft.PriceQuote;
import craft.Recipe;
import org.junit.jupiter.api.Test;
import repo.ItemRepository;
import repo.tp.TpPriceRepository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** API shape of random-item Forge recipes (STORY-CRAFT-434). */
class MysticForgeRandomItemApiTest {

    private static final Recipe RANDOM = Recipe.forgeRandomItem(-1, 500, 1, List.of(500, 501),
            List.of(new Ingredient(7, 2)));

    @Test
    void catalogueRowListsThePossibleOutputsWithNamesAndNoPriceAndTheMenuSetIncludesThem() throws Exception {
        var catalog = new MysticForgeCatalog(List.of(RANDOM), 0, "test");
        var items = new ItemRepository() {
            @Override public Map<Integer, ItemInfo> loadItems(Set<Integer> ids) {
                assertTrue(ids.containsAll(Set.of(500, 501)), "possible outputs are in the metadata demand: " + ids);
                Map<Integer, ItemInfo> m = new HashMap<>();
                m.put(500, new ItemInfo(500, "Capacitor", null, 0, "Trinket", null));
                m.put(501, new ItemInfo(501, "Other Capacitor", null, 0, "Trinket", null));
                return m;
            }
        };
        var tp = new TpPriceRepository() {
            @Override public Map<Integer, PriceQuote> loadCurrentTradeableQuotes(Set<Integer> ids) {
                return Map.of(500, new PriceQuote(100, 200));
            }
        };
        var controller = new MysticForgeApiController(null, null, () -> catalog, items, tp);
        var row = controller.recipes().recipes().stream().filter(r -> r.recipeId() == -1).findFirst().orElseThrow();
        assertEquals("RANDOM_ITEM", row.outcome());
        assertEquals(List.of(500, 501), row.possibleOutputs().stream().map(web.dto.MysticForgeDtos.Item::itemId).toList());
        assertEquals(List.of("Capacitor", "Other Capacitor"), row.possibleOutputs().stream().map(web.dto.MysticForgeDtos.Item::name).toList());
        assertNull(row.buyUnitCopper());
        assertNull(row.sellUnitCopper());
        assertNull(row.expectedMean());
        assertEquals("OTHER", row.category(), "category follows the item type");
    }

    @Test
    void projectCarriesThePossibleOutputsAndClaimsNoOutputEconomicsOrCompletion() {
        var tp = Map.of(7, new PriceQuote(5, 6), 500, new PriceQuote(900, 1000));
        var project = new ForgeProjectPlanner(List.of(RANDOM)).plan(RANDOM, 2, true,
                ForgeProjectPlanner.Inventory.shared(Map.of()), ForgeProjectPlanner.Context.NONE, Map.of(), tp);
        var data = new CraftingProfitService.ForgeProjectData(project, true, true, 2, new HashMap<>(), tp, true,
                Map.of(), null, null, List.of(), false, null, "https://w/x", RANDOM.possibleOutputs);
        var dto = MysticForgeApiController.toProject(data, null);
        assertEquals("RANDOM_ITEM", dto.outcome());
        assertEquals(List.of(500, 501), dto.possibleOutputs().stream().map(web.dto.MysticForgeDtos.Item::itemId).toList());
        assertNull(dto.guaranteedOutput());
        assertNull(dto.economics());
        assertNull(dto.comparison());
        assertEquals(4, dto.shopping().getFirst().toAcquire());
    }
}
