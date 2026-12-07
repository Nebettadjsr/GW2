package craft;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Reference requirement table of the planner. Specified from the planner's documentation: the table has three
 * ingredient columns (expansion stops there), a recipe cycle is cut off, a random-output recipe stays a material,
 * quantities beyond the exact JSON range are reported instead of wrapping, and owned progress is recorded separately
 * from the requirements. All numbers are hand-computed in the comments.
 */
class ForgeProjectRecipeTreeTest {

    private static final int WEAPON = 1000, PLATE = 2000, ORE = 3000, MYSTERY = 9999, COIN = 23;

    private static Recipe forge(int id, int out, int count, List<Ingredient> in, List<CurrencyRequirement> cur) {
        return new Recipe(-id, out, count, 0, "", in, cur, RecipeSource.MYSTIC_FORGE);
    }

    private static Recipe ordinary(int id, int out, int count, List<Ingredient> in) {
        return new Recipe(id, out, count, 400, "Weaponsmith", in);
    }

    // weapon: 2 plates + 5 coin per craft; plate: 5 ore per craft, 2 plates per craft
    private final Recipe weapon = forge(1, WEAPON, 1, List.of(new Ingredient(PLATE, 2)), List.of(new CurrencyRequirement(COIN, 5)));
    private final Recipe plate = ordinary(10, PLATE, 2, List.of(new Ingredient(ORE, 5)));
    private final ForgeProjectPlanner planner = LegacyForge.planner(List.of(weapon, plate));

    @Test
    void withoutProgressTheTableListsRequirementsOnly() {
        // 3 weapons: 3 crafts -> 6 plates -> 3 plate crafts -> 15 ore; currency 3 x 5 = 15 coin.
        var root = planner.recipeTree(weapon, 3, new ForgeProjectPlanner.Inventory(Map.of(), Map.of(), Map.of()),
                ForgeProjectPlanner.Context.NONE, Map.of(COIN, 99L), false);
        var plates = root.children().getFirst();
        assertEquals(6, plates.quantity());
        assertEquals(15, plates.children().getFirst().quantity());
        var coin = root.currencies().getFirst();
        assertEquals(15, coin.needed());
        assertNull(coin.acquired(), "no progress requested: owned wallet is not reported");
        assertNull(coin.progressPercent());
        assertEquals(0, root.acquired());
    }

    @Test
    void ownedOutputAndWalletAreRecordedAsProgressSeparatelyFromTheRequirement() {
        // 3 weapons wanted, 1 owned: 2 crafts remain. Currency covered by the owned weapon = 5 of 15; wallet 7 adds 7
        // -> 12 of 15 = 80 %. Item progress = 1 * 100 / 3 = 33 %. Plates are asked for 6 - 2*1 = 4 of which none owned.
        var inv = ForgeProjectPlanner.Inventory.shared(Map.of(WEAPON, 1L));
        var root = planner.recipeTree(weapon, 3, inv, ForgeProjectPlanner.Context.NONE, Map.of(COIN, 7L), true,
                ForgeSettings.ReduceMode.YES);
        assertEquals(1, root.acquired());
        assertEquals(33, root.progressPercent());
        var coin = root.currencies().getFirst();
        assertEquals(15, coin.needed());
        assertEquals(12L, coin.acquired());
        assertEquals(80, coin.progressPercent());
        assertTrue(coin.coveredByParent());
        var plates = root.children().getFirst();
        assertEquals(6, plates.quantity());
        assertEquals(2, plates.acquired(), "the plates of the already owned weapon are counted as covered by the parent");
        assertTrue(plates.coveredByParent());
    }

    @Test
    void unknownWalletLeavesCurrencyProgressUnknownUnlessFullyCovered() {
        var inv = ForgeProjectPlanner.Inventory.shared(Map.of(WEAPON, 2L));
        // 2 weapons wanted and owned: nothing left to craft, so the 10 coin are covered (progress 100 %), wallet unknown.
        var done = planner.recipeTree(weapon, 2, inv, ForgeProjectPlanner.Context.NONE, null, true,
                ForgeSettings.ReduceMode.YES);
        assertEquals(10L, done.currencies().getFirst().acquired());
        assertEquals(100, done.currencies().getFirst().progressPercent());
        var open = planner.recipeTree(weapon, 2, ForgeProjectPlanner.Inventory.shared(Map.of()),
                ForgeProjectPlanner.Context.NONE, null, true, ForgeSettings.ReduceMode.YES);
        assertNull(open.currencies().getFirst().acquired());
        assertNull(open.currencies().getFirst().progressPercent());
    }

    @Test
    void reduceNoIgnoresOwnedGoalOutput() {
        var root = planner.recipeTree(weapon, 1, ForgeProjectPlanner.Inventory.shared(Map.of(WEAPON, 1L)),
                ForgeProjectPlanner.Context.NONE, Map.of(), true, ForgeSettings.ReduceMode.NO);
        assertEquals(0, root.acquired(), "reduce NO never consumes the owned goal output");
        assertEquals(0, root.progressPercent());
    }

    @Test
    void aRecipeCycleIsCutOffInsteadOfExpandingForever() {
        int x = 11, y = 12;
        Recipe a = ordinary(21, x, 1, List.of(new Ingredient(y, 1)));
        Recipe b = ordinary(22, y, 1, List.of(new Ingredient(x, 1)));
        var root = LegacyForge.planner(List.of(a, b)).recipeTree(a, 1);
        // The item-cycle rule decides before expanding: y's producer needs x, which is produced above, so y is the leaf
        // (it used to expand once more and cut at x).
        var y1 = root.children().getFirst();
        assertEquals(y, y1.itemId());
        assertEquals(ItemCycles.REASON, y1.cutoff());
        assertTrue(y1.children().isEmpty());
        assertNull(root.cutoff());
    }

    private static final int SLIVER = 20802, CRYSTAL = 24277, ORB = 24278, POWDER = 24276, CONVERTER = 36000;

    /** The real Arcane ring: Sliver (Forge, 11 out) <- Crystal <- Orb <- Sliver. */
    static List<Recipe> arcaneRing() {
        return List.of(
                forge(2080201, SLIVER, 11, List.of(new Ingredient(CONVERTER, 1), new Ingredient(SLIVER, 1),
                        new Ingredient(CRYSTAL, 25), new Ingredient(POWDER, 25)), List.of()),
                ordinary(31, CRYSTAL, 1, List.of(new Ingredient(ORB, 25))),
                ordinary(32, ORB, 1, List.of(new Ingredient(SLIVER, 25))));
    }

    @Test
    void anItemRingIsNotExpandedInTheRecipeTree() {
        List<Recipe> ring = arcaneRing();
        var root = LegacyForge.planner(ring).recipeTree(ring.getFirst(), 11);
        var crystal = root.children().stream().filter(c -> c.itemId() == CRYSTAL).findFirst().orElseThrow();
        assertEquals(ItemCycles.REASON, crystal.cutoff());
        assertTrue(crystal.children().isEmpty());
    }

    @Test
    void aTwoRecipeItemRingIsALeafInTheRecipeTree() {
        Recipe top = forge(5, WEAPON, 1, List.of(new Ingredient(PLATE, 1)), List.of());
        Recipe a = ordinary(41, PLATE, 1, List.of(new Ingredient(ORE, 1)));
        Recipe b = ordinary(42, ORE, 1, List.of(new Ingredient(WEAPON, 1)));
        var root = LegacyForge.planner(List.of(top, a, b)).recipeTree(top, 1);
        var plateNode = root.children().getFirst();
        assertEquals(ItemCycles.REASON, plateNode.cutoff());
        assertTrue(plateNode.children().isEmpty());
    }

    @Test
    void anItemCycleLeafKeepsNoCurrencyRowsAndNeverDebitsTheWallet() {
        int b = 4001, d = 4002;
        Recipe top = forge(6, WEAPON, 1, List.of(new Ingredient(b, 1), new Ingredient(d, 1)), List.of());
        Recipe cyclic = forge(51, b, 1, List.of(new Ingredient(WEAPON, 1)), List.of(new CurrencyRequirement(COIN, 5)));
        Recipe plain = forge(52, d, 1, List.of(new Ingredient(ORE, 1)), List.of(new CurrencyRequirement(COIN, 5)));
        var root = LegacyForge.planner(List.of(top, cyclic, plain)).recipeTree(top, 1,
                ForgeProjectPlanner.Inventory.shared(Map.of()), ForgeProjectPlanner.Context.NONE, Map.of(COIN, 5L), true,
                ForgeSettings.ReduceMode.YES);
        var bNode = root.children().stream().filter(c -> c.itemId() == b).findFirst().orElseThrow();
        var dNode = root.children().stream().filter(c -> c.itemId() == d).findFirst().orElseThrow();
        assertEquals(ItemCycles.REASON, bNode.cutoff());
        assertTrue(bNode.currencies().isEmpty());
        assertNull(bNode.copper());
        assertEquals(5L, dNode.currencies().getFirst().acquired(), "D keeps the whole wallet B would have taken");
        assertEquals(100, dNode.currencies().getFirst().progressPercent());
    }

    @Test
    void expansionStopsAtTheThirdIngredientColumn() {
        // chain 101 <- 102 <- 103 <- 104 <- 105: root plus three columns are shown, 105 is not expanded.
        Recipe r1 = ordinary(31, 101, 1, List.of(new Ingredient(102, 1)));
        Recipe r2 = ordinary(32, 102, 1, List.of(new Ingredient(103, 1)));
        Recipe r3 = ordinary(33, 103, 1, List.of(new Ingredient(104, 1)));
        Recipe r4 = ordinary(34, 104, 1, List.of(new Ingredient(105, 1)));
        var root = LegacyForge.planner(List.of(r1, r2, r3, r4)).recipeTree(r1, 1);
        var col3 = root.children().getFirst().children().getFirst().children().getFirst();
        assertEquals(104, col3.itemId());
        assertTrue(col3.children().isEmpty(), "the fourth level is not expanded");
        assertNull(col3.cutoff());
    }

    @Test
    void quantityBeyondTheExactJsonRangeIsReportedNotWrapped() {
        // 2 plates per weapon craft: 2 * MAX_SAFE exceeds 2^53-1.
        var root = planner.recipeTree(weapon, ForgeProjectPlanner.MAX_SAFE);
        assertEquals("Quantity exceeds the supported range", root.cutoff());
        assertTrue(root.children().isEmpty());
        assertEquals(ForgeProjectPlanner.MAX_SAFE, root.quantity());
    }

    @Test
    void aRandomOutputRecipeStaysAMaterialAndIsNotExpanded() {
        Recipe random = Recipe.forgeWithExpectedYield(-5, MYSTERY, ExpectedYield.of("3.5", 1, 6),
                List.of(new Ingredient(ORE, 1)));
        var root = LegacyForge.planner(List.of(random)).recipeTree(random, 2);
        assertTrue(root.children().isEmpty());
        assertNull(root.copper());
    }

    @Test
    void vendorRecipeReportsCopperPerCraftRoundedUp() {
        // 5 units per purchase at 100 copper: 7 units need ceil(7/5) = 2 purchases = 200 copper.
        Recipe vendor = Recipe.vendor(-1_000_000_002, ORE, 5, List.of(), 100);
        var root = LegacyForge.planner(List.of(vendor)).recipeTree(vendor, 7);
        assertEquals(200L, root.copper());
    }

    @Test
    void cloverIsEstimatedByAttemptsAndItsInputsAreApproximate() {
        // 31 % success: 2 clovers need ceil(2 * 100 / 31) = ceil(6.45) = 7 attempts.
        Recipe top = forge(2, WEAPON + 1, 1, List.of(new Ingredient(ForgeProjectPlanner.MYSTIC_CLOVER, 1)), List.of());
        var root = LegacyForge.planner(List.of(top)).recipeTree(top, 2);
        var clover = root.children().getFirst();
        assertEquals(7L, clover.attempts());
        assertFalse(clover.children().isEmpty());
        assertTrue(clover.children().stream().allMatch(ForgeProjectPlanner.RecipePart::approximate));
    }

    @Test
    void pathItemIdsListsOutputInputsAndProducerInputsButNoCurrency() {
        assertEquals(java.util.Set.of(WEAPON, PLATE, ORE), planner.pathItemIds(weapon));
    }

    @Test
    void pathItemIdsDropsNonPositiveIdsAndSurvivesACycle() {
        int x = 11, y = 12;
        Recipe a = ordinary(21, x, 1, List.of(new Ingredient(y, 1), new Ingredient(-5, 1)));
        Recipe b = ordinary(22, y, 1, List.of(new Ingredient(x, 1)));
        assertEquals(java.util.Set.of(x, y), LegacyForge.planner(List.of(a, b)).pathItemIds(a));
    }
}
