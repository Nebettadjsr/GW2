package web;

import application.CraftingProfitService;
import craft.CurrencyRequirement;
import craft.ForgeProjectPlanner;
import craft.ForgeSettings;
import craft.Ingredient;
import craft.PriceQuote;
import craft.Recipe;
import craft.RecipeSource;
import org.junit.jupiter.api.Test;
import web.dto.MysticForgeDtos.NodeDto;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class MysticForgeCraftInfoTest {
    private static final int ROOT = 1000, PLATE = 2000, ORE = 3000, PLATE_RECIPE = 10;

    private static NodeDto plateNode(Set<Integer> known, Set<Integer> autoLearned, Set<Integer> sheets) {
        Recipe root = new Recipe(-1, ROOT, 1, 0, "", List.of(new Ingredient(PLATE, 1)), List.<CurrencyRequirement>of(),
                RecipeSource.MYSTIC_FORGE);
        Recipe plate = new Recipe(PLATE_RECIPE, PLATE, 1, 400, "Weaponsmith, Armorsmith", List.of(new Ingredient(ORE, 5)));
        var context = new ForgeProjectPlanner.Context(List.of(), known, null, Map.of(), autoLearned, sheets);
        Map<Integer, PriceQuote> tp = Map.of(ORE, new PriceQuote(1, 5));
        var project = new ForgeProjectPlanner(List.of(root, plate)).plan(root, 1, true,
                ForgeProjectPlanner.Inventory.shared(Map.of()), context, null, tp, ForgeSettings.DEFAULT);
        var dto = MysticForgeApiController.toProject(
                new CraftingProfitService.ForgeProjectData(project, false, true, 1, new HashMap<>(), tp, true), null);
        assertNull(dto.tree().craftInfo(), "a Forge step has no craftInfo");
        return dto.tree().children().getFirst();
    }

    private static void assertInfo(String state, NodeDto node) {
        assertNotNull(node.craftInfo());
        assertEquals(List.of("Weaponsmith", "Armorsmith"), node.craftInfo().disciplines());
        assertEquals(400, node.craftInfo().rating());
        assertEquals(state, node.craftInfo().state());
    }

    @Test
    void anUnlockedOrdinaryRecipeIsUnlocked() {
        assertInfo("UNLOCKED", plateNode(Set.of(PLATE_RECIPE), Set.of(), Set.of()));
    }

    @Test
    void anAutoLearnedRecipeIsUnlockedEvenWithoutUnlockData() {
        assertInfo("UNLOCKED", plateNode(null, Set.of(PLATE_RECIPE), Set.of()));
    }

    @Test
    void aLockedRecipeWithoutRecipeSheetIsDiscover() {
        assertInfo("DISCOVER", plateNode(Set.of(), Set.of(), Set.of()));
    }

    @Test
    void aLockedRecipeLearnedFromAnItemIsRecipeSheet() {
        assertInfo("RECIPE_SHEET", plateNode(Set.of(), Set.of(), Set.of(PLATE_RECIPE)));
    }

    @Test
    void anUnlockedRecipeThatIsAlsoASheetRecipeIsUnlocked() {
        assertInfo("UNLOCKED", plateNode(Set.of(PLATE_RECIPE), Set.of(), Set.of(PLATE_RECIPE)));
    }

    @Test
    void withoutUnlockDataTheStateIsUnknown() {
        assertInfo("UNKNOWN", plateNode(null, Set.of(), Set.of(PLATE_RECIPE)));
    }
}
