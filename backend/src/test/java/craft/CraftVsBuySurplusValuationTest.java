package craft;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static craft.CraftTestFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * STORY-DOM-026: with Use own materials and Allow buying on, the planner keeps the better of the per-craft
 * cheapest-route plan and the owned-first plan, so the reported total is never worse than the owned route.
 */
class CraftVsBuySurplusValuationTest {
    private static final int OUT = 100;
    private static final int MID = 200;
    private static final int RAW = 300;
    private static final CraftingSettings OWN_AND_BUY = new CraftingSettings(true, true, 100_000, false, false, false).withExpertMode(true);

    /** MID is made 5 per craft from 5 owned RAW (quote 50 -> 212 after the 15% fee (250 - 38) per batch). */
    private static PlannerContext ctx(Recipe root, Recipe mid, int midBuy, int rootSell) {
        return context(Map.of(OUT, List.of(root), MID, List.of(mid)),
                Map.of(OUT, quote(rootSell, rootSell), MID, quote(midBuy, midBuy), RAW, quote(50, 50)),
                OWN_AND_BUY, Set.of(1, 2));
    }

    private static long profit(RecipeSimulationResult r, int rootSell) {
        long sell = (long) rootSell * r.getCraftCount();
        return sell - r.getBuyCostTotal() - r.getOpportunityCostTotal();
    }

    @Test
    void multiOutputFixtureTotalIsNeverWorseThanTheOwnedRoute() {
        Recipe root = recipe(1, OUT, List.of(ingredient(MID, 1)));
        Recipe mid = recipe(2, MID, 5, List.of(ingredient(RAW, 5)));
        PlannerContext c = ctx(root, mid, 60, 1000);
        RecipeSimulationResult chosen = new RecipeSimulator(new CraftingResolver(), 5, false)
                .simulateRecipe(root, c, new PlanState(Map.of(RAW, 5)));
        RecipeSimulationResult ownedOnly = new RecipeSimulator(new CraftingResolver(), 5, false)
                .simulateRecipe(root, ctx(root, mid, 0, 1000), new PlanState(Map.of(RAW, 5)));
        assertEquals(5, chosen.getCraftCount());
        assertEquals(0, chosen.getBuyCostTotal(), "owned route: nothing bought");
        assertEquals(212, chosen.getOpportunityCostTotal(), "5 x 50 gross less the 15% fee, charged once (250 - 38)");
        assertTrue(profit(chosen, 1000) >= profit(ownedOnly, 1000));
    }

    @Test
    void singleCraftBuysAtSixtyWhenThatIsCheaperThanTheWholeBatch() {
        Recipe root = recipe(1, OUT, List.of(ingredient(MID, 1)));
        Recipe mid = recipe(2, MID, 5, List.of(ingredient(RAW, 5)));
        RecipeSimulationResult result = new RecipeSimulator(new CraftingResolver(), 1, false)
                .simulateRecipe(root, ctx(root, mid, 60, 1000), new PlanState(Map.of(RAW, 5)));
        assertEquals(1, result.getCraftCount());
        assertEquals(60, result.getBuyCostTotal() + result.getOpportunityCostTotal(),
                "one craft: buying MID at 60 beats spending 212 of owned materials (leftover surplus has no credit)");
    }

    @Test
    void perCraftBuyingWinsWhenTheOwnedRouteIsOnlyOneCraft() {
        Recipe root = recipe(1, OUT, List.of(ingredient(MID, 1)));
        Recipe mid = recipe(2, MID, 1, List.of(ingredient(RAW, 5)));
        // 5 owned RAW make exactly one MID (opportunity 212); buying MID at 60 allows many crafts.
        RecipeSimulationResult result = new RecipeSimulator(new CraftingResolver(), 5, false)
                .simulateRecipe(root, ctx(root, mid, 60, 1000), new PlanState(Map.of(RAW, 5)));
        assertEquals(5, result.getCraftCount());
        assertTrue(result.getBuyCostTotal() >= 240, "buying wins: " + result.getBuyCostTotal());
    }
}
