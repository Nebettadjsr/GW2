package craft;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Material list of batch targets (expected-yield, unknown-quantity and random-item roots): the root is expanded for the
 * planned batch count, below it the fixed rules apply, and an expected-yield recipe inside the tree stays a material.
 * Numbers are hand-computed in the comments.
 */
class ForgeBatchRecipeTreeTest {

    private static final int OUT = 5000, ORE = 3000, DUST = 3100, PLATE = 3200, INNER = 6000, SEED_OUT = 7000;
    private static final ForgeProjectPlanner.Inventory NO_STOCK = new ForgeProjectPlanner.Inventory(Map.of(), Map.of(), Map.of());

    private static ForgeProjectPlanner.RecipePart tree(Recipe root, long batches, List<Recipe> producers) {
        var planner = LegacyForge.planner(producers);
        var project = planner.plan(root, batches, true, NO_STOCK, ForgeProjectPlanner.Context.NONE, Map.of(), Map.of(), LegacyForge.SETTINGS);
        return planner.batchRecipeTree(root, batches, project.tree().needed(), NO_STOCK, ForgeProjectPlanner.Context.NONE,
                Map.of(), true, ForgeSettings.DailyMode.CRAFT);
    }

    private static long quantityOf(ForgeProjectPlanner.RecipePart part, int itemId) {
        return part.children().stream().filter(c -> c.itemId() == itemId).findFirst().orElseThrow().quantity();
    }

    private static List<Ingredient> inputs() {
        return List.of(new Ingredient(ORE, 2), new Ingredient(DUST, 5));
    }

    @Test
    void expectedRootIngredientsAreCountTimesThePlannedBatches() {
        // 3 batches: 2 ore x 3 = 6, 5 dust x 3 = 15; root row quantity = guaranteed output 3 x min(5) = 15.
        Recipe root = Recipe.forgeWithExpectedYield(-1, OUT, ExpectedYield.of("6.9", 5, 12), inputs());
        var part = tree(root, 3, List.of(root));
        assertEquals(15, part.quantity());
        assertEquals(6, quantityOf(part, ORE));
        assertEquals(15, quantityOf(part, DUST));
    }

    @Test
    void unknownQuantityRootUsesTheEnteredBatches() {
        Recipe root = Recipe.forgeUnknownQuantity(-2, OUT, 1, inputs());
        var part = tree(root, 2, List.of(root));
        assertEquals(4, quantityOf(part, ORE));
        assertEquals(10, quantityOf(part, DUST));
    }

    @Test
    void randomItemRootUsesTheEnteredBatches() {
        Recipe root = Recipe.forgeRandomItem(-3, OUT, 1, List.of(OUT, OUT + 1), inputs());
        var part = tree(root, 2, List.of(root));
        assertEquals(4, quantityOf(part, ORE));
        assertEquals(10, quantityOf(part, DUST));
    }

    @Test
    void subIngredientsExpandLikeAFixedProject() {
        // 3 batches need 6 plates; the ordinary plate recipe makes 2 per craft from 5 ore: 3 crafts -> 15 ore.
        Recipe root = Recipe.forgeWithExpectedYield(-4, OUT, ExpectedYield.of("6.9", 5, 12), List.of(new Ingredient(PLATE, 2)));
        Recipe plate = new Recipe(10, PLATE, 2, 400, "Weaponsmith", List.of(new Ingredient(ORE, 5)));
        var plates = tree(root, 3, List.of(root, plate)).children().getFirst();
        assertEquals(6, plates.quantity());
        assertEquals(15, plates.children().getFirst().quantity());
    }

    @Test
    void anExpectedYieldRecipeInsideTheTreeIsStillNotExpanded() {
        // The inner expected-yield producer of INNER stays a material: no children, no crafts of its own.
        Recipe inner = Recipe.forgeWithExpectedYield(-5, INNER, ExpectedYield.of("3", 2, 4), List.of(new Ingredient(ORE, 1)));
        Recipe root = Recipe.forgeWithExpectedYield(-6, OUT, ExpectedYield.of("6.9", 5, 12), List.of(new Ingredient(INNER, 2)));
        var part = tree(root, 3, List.of(root, inner));
        var material = part.children().getFirst();
        assertEquals(6, material.quantity());
        assertTrue(material.children().isEmpty());

        // The same holds in a fixed project: planner.recipeTree never expands it.
        Recipe fixed = new Recipe(-7, OUT, 1, 0, "", List.of(new Ingredient(INNER, 2)), List.of(), RecipeSource.MYSTIC_FORGE);
        var fixedTree = LegacyForge.planner(List.of(fixed, inner)).recipeTree(fixed, 3, NO_STOCK);
        assertTrue(fixedTree.children().getFirst().children().isEmpty());
    }

    @Test
    void selfSeedRowShowsOnlyTheExternalSeedUnits() {
        // Seed 1 of its own output per batch, min 10: 3 batches need 1 + 2 x (1 - 1) = 1 external seed; dust 5 x 3 = 15.
        Recipe root = Recipe.forgeWithExpectedYield(-8, SEED_OUT, ExpectedYield.of("18", 10, 40),
                List.of(new Ingredient(SEED_OUT, 1), new Ingredient(DUST, 5)));
        var part = tree(root, 3, List.of(root));
        assertEquals(1, quantityOf(part, SEED_OUT));
        assertEquals(15, quantityOf(part, DUST));
        assertEquals(28, part.quantity(), "net guaranteed output: 30 gross - 2 reused seeds");
    }

    @Test
    void unknownQuantityRootWithItsOwnOutputAsIngredientKeepsCountTimesBatches() {
        // Blade Shard shape: the output is also an ingredient, but without an expected yield nothing is reused.
        // 2 batches need 1 x 2 = 2 of the output item and 5 x 2 = 10 dust; none owned, so progress covers nothing.
        Recipe root = Recipe.forgeUnknownQuantity(-10, SEED_OUT, 1,
                List.of(new Ingredient(SEED_OUT, 1), new Ingredient(DUST, 5)));
        var planner = LegacyForge.planner(List.of(root));
        var project = planner.plan(root, 2, true, NO_STOCK, ForgeProjectPlanner.Context.NONE, Map.of(), Map.of(), LegacyForge.SETTINGS);
        var part = tree(root, 2, List.of(root));
        assertEquals(2, quantityOf(part, SEED_OUT));
        assertEquals(10, quantityOf(part, DUST));
        var progress = planner.batchMaterialProgress(root, NO_STOCK, ForgeProjectPlanner.Context.NONE, Map.of(), project);
        assertEquals(0.0, progress.percent());
    }

    @Test
    void ownedRootOutputEarnsNoCreditAndProgressFollowsTheSameTree() {
        // Owned output is not credited; owning half of the 15 dust and 6 ore: ore 100 %, dust 0 -> equal shares.
        Recipe root = Recipe.forgeWithExpectedYield(-9, OUT, ExpectedYield.of("6.9", 5, 12), inputs());
        var planner = LegacyForge.planner(List.of(root));
        var inv = ForgeProjectPlanner.Inventory.shared(Map.of(OUT, 50L, ORE, 6L));
        var project = planner.plan(root, 3, true, inv, ForgeProjectPlanner.Context.NONE, Map.of(), Map.of(), LegacyForge.SETTINGS);
        var part = planner.batchRecipeTree(root, 3, project.tree().needed(), inv, ForgeProjectPlanner.Context.NONE,
                Map.of(), true, ForgeSettings.DailyMode.CRAFT);
        assertEquals(0, part.acquired());
        assertEquals(6, part.children().getFirst().acquired());
        var progress = planner.batchMaterialProgress(root, inv, ForgeProjectPlanner.Context.NONE, Map.of(), project);
        assertEquals(50.0, progress.percent());
        assertFalse(progress.estimated());
    }
}
