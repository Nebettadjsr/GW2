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
        var entry = new ItemAcquisition("ACHIEVEMENT", "Some Clover source", null, null, null, List.of(), null, List.of(), List.of(), null, null, false);
        Project p = MysticForgeApiController.toProject(new CraftingProfitService.ForgeProjectData(
                plan, false, false, 1, new HashMap<>(), tp, true), null, Map.of(clover, List.of(entry)));

        NodeDto node = child(p, clover);
        assertNull(node.recipeId(), "the estimate has no producer recipe");
        assertFalse(node.children().isEmpty(), "the estimate is expanded into its inputs");
        assertTrue(node.acquisition().isEmpty());
    }

    @Test
    void noteAndDiscontinuedReachTheLeafAndDefaultToNullAndFalse() {
        var withNote = new ItemAcquisition("OTHER", "?", null, null, null, List.of(), null, List.of(), List.of(), null, "Was sold once", true);
        var plain = new ItemAcquisition("OTHER", "?", null, null, null, List.of(), null, List.of(), List.of(), null, null, false);
        Project p = project(Map.of(SPARK, List.of(withNote), ORE, List.of(plain)));

        var noted = child(p, SPARK).acquisition().get(0);
        assertEquals("Was sold once", noted.note());
        assertTrue(noted.discontinued());
        var bare = child(p, ORE).acquisition().get(0);
        assertNull(bare.note());
        assertFalse(bare.discontinued());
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
                List.of(), List.of(), null, null, false);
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

    @Test
    void everyItemReferenceCarriesRarityAndMissingOrBlankRarityIsNull() {
        Recipe root = new Recipe(-7, 900, 1, 0, "", List.of(new Ingredient(SPARK, 1), new Ingredient(ORE, 2)), List.of(), RecipeSource.MYSTIC_FORGE);
        var planner = new craft.ForgeProjectPlanner(List.of(root));
        var inv = craft.ForgeProjectPlanner.Inventory.shared(Map.of());
        var plan = planner.plan(root, 1, false, inv, craft.ForgeProjectPlanner.Context.NONE, Map.of(), TP, craft.ForgeSettings.DEFAULT);
        var table = planner.recipeTree(root, 1, inv);
        Map<Integer, repo.ItemRepository.ItemInfo> info = new HashMap<>();
        info.put(900, new repo.ItemRepository.ItemInfo(900, "Out", null, 0, null, null, "Legendary", null));
        info.put(SPARK, new repo.ItemRepository.ItemInfo(SPARK, "Spark", null, 0, null, null, "Ascended", null));
        info.put(ORE, new repo.ItemRepository.ItemInfo(ORE, "Ore", null, 0, null, null, "  ", null));

        Project p = MysticForgeApiController.toProject(new CraftingProfitService.ForgeProjectData(
                plan, false, false, 1, info, TP, true, Map.of(), table, null,
                List.of(new Ingredient(SPARK, 1), new Ingredient(ORE, 2))), null);

        assertEquals("Legendary", p.output().rarity());
        assertEquals("Ascended", child(p, SPARK).item().rarity());
        assertNull(child(p, ORE).item().rarity(), "blank rarity is null");
        var sparkLine = p.shopping().stream().filter(l -> l.item().itemId() == SPARK).findFirst().orElseThrow();
        assertEquals("Ascended", sparkLine.item().rarity());
        var sparkPart = p.recipeTree().children().stream().filter(c -> c.item().itemId() == SPARK).findFirst().orElseThrow();
        assertEquals("Ascended", sparkPart.item().rarity());
        assertEquals("Ascended", p.baseIngredients().get(0).item().rarity());
        assertNull(p.baseIngredients().get(1).item().rarity());
        assertNull(MysticForgeApiController.toProject(new CraftingProfitService.ForgeProjectData(
                plan, false, false, 1, new HashMap<>(), TP, true), null).output().rarity(), "no item info gives null");
    }

    @Test
    void outputAcquisitionCarriesTheOutputsEntriesAndIsEmptyWithoutAny() {
        int clover = craft.ForgeProjectPlanner.MYSTIC_CLOVER;
        var vendors = MysticForgeCatalogLoader.bundled().acquisitions().get(clover);
        assertTrue(vendors.stream().filter(a -> "VENDOR".equals(a.kind())).count() > 1, "the catalogue lists vendors for Clover");
        Recipe root = new Recipe(-10, clover, 1, 0, "", List.of(new Ingredient(ORE, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        Map<Integer, PriceQuote> tp = Map.of(ORE, new PriceQuote(1, 100));
        var plan = new craft.ForgeProjectPlanner(List.of(root)).plan(root, 1, false,
                craft.ForgeProjectPlanner.Inventory.shared(Map.of()), craft.ForgeProjectPlanner.Context.NONE,
                Map.of(), tp, craft.ForgeSettings.DEFAULT);
        var data = new CraftingProfitService.ForgeProjectData(plan, false, false, 1, new HashMap<>(), tp, true);

        Project with = MysticForgeApiController.toProject(data, null, MysticForgeCatalogLoader.bundled().acquisitions());
        assertEquals(vendors, with.outputAcquisition());
        assertTrue(with.outputAcquisition().stream().anyMatch(a -> "VENDOR".equals(a.kind())));
        assertTrue(MysticForgeApiController.toProject(data, null, Map.of()).outputAcquisition().isEmpty());
        assertTrue(project(MysticForgeCatalogLoader.bundled().acquisitions()).outputAcquisition().isEmpty(),
                "an output without entries gives an empty list");
    }
}
