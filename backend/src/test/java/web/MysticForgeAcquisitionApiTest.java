package web;

import craft.Ingredient;
import craft.ItemAcquisition;
import craft.Recipe;
import craft.RecipeSource;
import application.CraftingProfitService;
import craft.PriceQuote;
import org.junit.jupiter.api.Test;
import parser.MysticForgeCatalogLoader;
import web.dto.MysticForgeDtos.NodeDto;
import web.dto.MysticForgeDtos.Project;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Acquisition entries ride on producer-less leaves of the project tree and never change a total. */
class MysticForgeAcquisitionApiTest {

    private static final int SPARK = 81729;
    private static final int ORE = 19700;
    private static final Map<Integer, PriceQuote> TP = Map.of(ORE, new PriceQuote(1, 100), SPARK, new PriceQuote(1, 5000), 900, new PriceQuote(1000, 2000));

    private static Project project(Map<Integer, List<ItemAcquisition>> acquisitions) {
        Recipe root = new Recipe(-7, 900, 1, 0, "", List.of(new Ingredient(SPARK, 1), new Ingredient(ORE, 2)), List.of(), RecipeSource.MYSTIC_FORGE);
        var planner = new craft.ForgeProjectPlanner(List.of(root));
        var plan = planner.plan(root, 1, false, craft.ForgeProjectPlanner.Inventory.shared(Map.of()),
                craft.ForgeProjectPlanner.Context.NONE, Map.of(), TP, craft.ForgeSettings.DEFAULT);
        return MysticForgeApiController.toProject(new CraftingProfitService.ForgeProjectData(
                plan, false, false, 1, new HashMap<>(), TP, true), null, acquisitions);
    }

    private static NodeDto child(Project p, int itemId) {
        return p.tree().children().stream().filter(c -> c.item().itemId() == itemId).findFirst().orElseThrow();
    }

    @Test
    void sparkLeafCarriesItsAchievementWhileTotalsAndShoppingStayIdentical() {
        Project with = project(MysticForgeCatalogLoader.bundled().acquisitions());
        Project without = project(Map.of());

        var spark = child(with, SPARK).acquisition();
        assertEquals("ACHIEVEMENT", spark.get(0).kind());
        assertEquals("Aurora II: Empowering", spark.get(0).name());
        assertTrue(child(without, SPARK).acquisition().isEmpty());
        assertTrue(with.tree().acquisition().isEmpty(), "the root has a producer");
        assertTrue(child(with, ORE).acquisition().isEmpty(), "an item with no entry gets an empty list");

        assertFalse(with.shopping().isEmpty());
        assertEquals(without.shopping(), with.shopping());
        assertEquals(without.currencies(), with.currencies());
        assertEquals(without.knownGoldCopper(), with.knownGoldCopper());
        assertEquals(without.economics(), with.economics());
        assertEquals(without.comparison(), with.comparison());
        assertEquals(without.complete(), with.complete());
        assertEquals(child(without, SPARK).toAcquire(), child(with, SPARK).toAcquire());
    }

    @Test
    void expandedCloverEstimateWithChildrenCarriesNoAcquisition() {
        int clover = craft.ForgeProjectPlanner.MYSTIC_CLOVER;
        Map<Integer, PriceQuote> tp = Map.of(900, new PriceQuote(1000, 2000));
        Recipe root = new Recipe(-8, 900, 1, 0, "", List.of(new Ingredient(clover, 3)), List.of(), RecipeSource.MYSTIC_FORGE);
        var plan = new craft.ForgeProjectPlanner(List.of(root)).plan(root, 1, false,
                craft.ForgeProjectPlanner.Inventory.shared(Map.of()), craft.ForgeProjectPlanner.Context.NONE,
                Map.of(), tp, craft.ForgeSettings.DEFAULT);
        var entry = new ItemAcquisition("ACHIEVEMENT", "Some Clover source", null, null, null, List.of(), null, List.of(), List.of(), null);
        Project p = MysticForgeApiController.toProject(new CraftingProfitService.ForgeProjectData(
                plan, false, false, 1, new HashMap<>(), tp, true), null, Map.of(clover, List.of(entry)));

        NodeDto node = child(p, clover);
        assertNull(node.recipeId(), "the estimate has no producer recipe");
        assertFalse(node.children().isEmpty(), "the estimate is expanded into its inputs");
        assertTrue(node.acquisition().isEmpty());
    }

    @Test
    void recipeTableLeafCarriesAchievementAndPartWithChildrenCarriesNone() {
        int clover = craft.ForgeProjectPlanner.MYSTIC_CLOVER;
        Map<Integer, PriceQuote> tp = Map.of(900, new PriceQuote(1000, 2000));
        Recipe root = new Recipe(-9, 900, 1, 0, "", List.of(new Ingredient(SPARK, 1), new Ingredient(clover, 3)),
                List.of(), RecipeSource.MYSTIC_FORGE);
        var planner = new craft.ForgeProjectPlanner(List.of(root));
        var inv = craft.ForgeProjectPlanner.Inventory.shared(Map.of());
        var plan = planner.plan(root, 1, false, inv, craft.ForgeProjectPlanner.Context.NONE, Map.of(), tp,
                craft.ForgeSettings.DEFAULT);
        var table = planner.recipeTree(root, 1, inv);
        var cloverEntry = new ItemAcquisition("ACHIEVEMENT", "Some Clover source", null, null, null, List.of(), null,
                List.of(), List.of(), null);
        var acquisitions = new HashMap<>(MysticForgeCatalogLoader.bundled().acquisitions());
        acquisitions.put(clover, List.of(cloverEntry));

        Project p = MysticForgeApiController.toProject(new CraftingProfitService.ForgeProjectData(
                plan, false, false, 1, new HashMap<>(), tp, true, Map.of(), table, null, List.of()), null, acquisitions);

        var parts = p.recipeTree().children();
        var spark = parts.stream().filter(c -> c.item().itemId() == SPARK).findFirst().orElseThrow();
        assertTrue(spark.children().isEmpty());
        assertEquals("ACHIEVEMENT", spark.acquisition().get(0).kind());
        assertTrue(p.recipeTree().acquisition().isEmpty(), "the root has children");
        var cloverPart = parts.stream().filter(c -> c.item().itemId() == clover).findFirst().orElseThrow();
        assertFalse(cloverPart.children().isEmpty(), "the Clover estimate is expanded");
        assertTrue(cloverPart.acquisition().isEmpty());
    }
}
