package craft;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Midpoint-mean and unknown-quantity Forge recipes: planned, but never relied on (STORY-CRAFT-433). */
class ForgeUnknownQuantityPlannerTest {

    private static final int OUT = 1000, SEED = 1001, A = 2000, B = 2001, WALLET_CURRENCY = 23;

    private static final Recipe UNKNOWN = Recipe.forgeUnknownQuantity(-1, OUT, 3,
            List.of(new Ingredient(A, 2), new Ingredient(B, 1)));
    private static final Recipe MIDPOINT = Recipe.forgeWithExpectedYield(-2, SEED,
            ExpectedYield.of("4", 1, 7, ExpectedYield.MeanSource.MIDPOINT),
            List.of(new Ingredient(SEED, 1), new Ingredient(A, 5)));

    @Test
    void unknownQuantityProjectListsEveryIngredientButClaimsNoOutputOrEconomics() {
        var planner = new ForgeProjectPlanner(List.of(UNKNOWN));
        var project = planner.plan(UNKNOWN, 2, true, ForgeProjectPlanner.Inventory.shared(Map.of()),
                ForgeProjectPlanner.Context.NONE, Map.of(WALLET_CURRENCY, 0L), Map.of(A, new PriceQuote(5, 6),
                        B, new PriceQuote(7, 8), OUT, new PriceQuote(900, 1000)));
        assertEquals(2, project.batches());
        assertEquals(List.of(A, B), project.items().stream().map(ForgeProjectPlanner.ItemLine::itemId).sorted().toList());
        assertEquals(4, project.items().stream().filter(l -> l.itemId() == A).findFirst().orElseThrow().missing());
        assertEquals(2, project.items().stream().filter(l -> l.itemId() == B).findFirst().orElseThrow().missing());
        assertEquals(-1, project.guaranteedOutput(), "not even the known minimum is claimed");
        assertNull(project.economics());
        assertNull(project.seed());
    }

    @Test
    void unknownQuantityAndMidpointRecipesAreNeverProducersInsideAnotherProject() {
        Recipe needsBoth = new Recipe(-3, 5000, 1, 0, "", List.of(new Ingredient(OUT, 1), new Ingredient(SEED, 1)),
                List.of(), RecipeSource.MYSTIC_FORGE);
        var project = new ForgeProjectPlanner(List.of(UNKNOWN, MIDPOINT, needsBoth)).plan(needsBoth, 1, true,
                ForgeProjectPlanner.Inventory.shared(Map.of()), ForgeProjectPlanner.Context.NONE, Map.of(), Map.of());
        assertTrue(project.steps().stream().allMatch(s -> s.recipeId() == needsBoth.recipeId),
                "both stay acquire-leaves: " + project.steps());
        assertEquals(1, project.items().stream().filter(l -> l.itemId() == OUT).findFirst().orElseThrow().missing());
        assertEquals(1, project.items().stream().filter(l -> l.itemId() == SEED).findFirst().orElseThrow().missing());
    }

    @Test
    void midpointExpectedProjectCountsOnlyTheMinimumAsGuaranteedOutputAndExpectedEconomicsUseTheMean() {
        var project = new ForgeProjectPlanner(List.of(MIDPOINT)).plan(MIDPOINT, 3, true,
                ForgeProjectPlanner.Inventory.shared(Map.of(SEED, 1L, A, 15L)), ForgeProjectPlanner.Context.NONE,
                Map.of(), Map.of(SEED, new PriceQuote(100, 100), A, new PriceQuote(1, 1)));
        // one external seed, then reuse of the guaranteed minimum (1) only: net guaranteed = 3*1 - 2*1 = 1
        assertEquals(1, project.guaranteedOutput());
        assertEquals(3, project.seed().grossGuaranteedOutput());
        assertEquals(0, new java.math.BigDecimal("12").compareTo(project.seed().grossExpectedOutput()), "3 batches x mean 4");
        assertNotNull(project.economics());
    }

    @Test
    void discreteRecipePlansWithItsMeanAndIsNeverAProducerInsideAnotherProject() {
        Recipe discrete = Recipe.forgeWithExpectedYield(-4, OUT,
                new ExpectedYield(new java.math.BigDecimal("10"), 10, 25, ExpectedYield.MeanSource.DISCRETE,
                        List.of(new ExpectedYield.Amount(10, null, false, false), new ExpectedYield.Amount(25, null, true, false))),
                List.of(new Ingredient(A, 1)));
        var own = new ForgeProjectPlanner(List.of(discrete)).plan(discrete, 3, true,
                ForgeProjectPlanner.Inventory.shared(Map.of(A, 3L)), ForgeProjectPlanner.Context.NONE, Map.of(),
                Map.of(A, new PriceQuote(1, 1), OUT, new PriceQuote(10, 10)));
        assertEquals(0, new java.math.BigDecimal("30").compareTo(own.seed().grossExpectedOutput()), "3 batches x mean 10");
        assertEquals(30, own.guaranteedOutput(), "the minimum is the only guaranteed stock");
        Recipe needsOut = new Recipe(-5, 5000, 1, 0, "", List.of(new Ingredient(OUT, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        var project = new ForgeProjectPlanner(List.of(discrete, needsOut)).plan(needsOut, 1, true,
                ForgeProjectPlanner.Inventory.shared(Map.of()), ForgeProjectPlanner.Context.NONE, Map.of(), Map.of());
        assertTrue(project.steps().stream().allMatch(s -> s.recipeId() == needsOut.recipeId), "acquire-leaf: " + project.steps());
        assertEquals(1, project.items().stream().filter(l -> l.itemId() == OUT).findFirst().orElseThrow().missing());
    }
}
