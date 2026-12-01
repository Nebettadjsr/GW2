package craft;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static craft.CraftTestFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * STORY-DOM-026: the craft-versus-buy choice must value a craft the way the plan total charges it. A craft
 * of a multi-output intermediate leaves surplus that the following crafts reuse, so judging it by the full
 * batch cost against one purchased unit (as if the surplus were worthless) makes the plan buy every unit.
 */
class CraftVsBuySurplusValuationTest {
    private static final int OUT = 100;
    private static final int MID = 200;
    private static final int RAW = 300;
    private static final CraftingSettings OWN_AND_BUY = new CraftingSettings(true, true, 100_000, false, false, false);

    /** MID is made 5 per craft from 5 owned RAW (quote 50 -> 212 after the 15% fee (250 - 38) per batch). */
    private static PlannerContext ctx(Recipe root, Recipe mid) {
        return context(Map.of(OUT, List.of(root), MID, List.of(mid)),
                Map.of(OUT, quote(1000, 1000), MID, quote(60, 60), RAW, quote(50, 50)),
                OWN_AND_BUY, Set.of(1, 2));
    }

    @Test
    void multiOutputIntermediateIsCraftedFromOwnedMaterialsWhenThatIsCheaperPerUnitThanBuying() {
        Recipe root = recipe(1, OUT, List.of(ingredient(MID, 1)));
        Recipe mid = recipe(2, MID, 5, List.of(ingredient(RAW, 5)));

        RecipeSimulationResult result = new RecipeSimulator(new CraftingResolver(), 5, false)
                .simulateRecipe(root, ctx(root, mid), new PlanState(Map.of(RAW, 5)));

        assertEquals(5, result.getCraftCount());
        assertEquals(0, result.getBuyCostTotal(), "owned route: nothing bought");
        assertEquals(212, result.getOpportunityCostTotal(), "5 x 50 gross less the 15% fee, charged once (250 - 38)");
    }

    @Test
    void routeChoiceCostsNeverExceedTheOwnedRouteTotal() {
        Recipe root = recipe(1, OUT, List.of(ingredient(MID, 1)));
        Recipe mid = recipe(2, MID, 5, List.of(ingredient(RAW, 5)));
        RecipeSimulationResult result = new RecipeSimulator(new CraftingResolver(), 5, false)
                .simulateRecipe(root, ctx(root, mid), new PlanState(Map.of(RAW, 5)));
        long chosen = (long) result.getBuyCostTotal() + result.getOpportunityCostTotal();
        assertTrue(chosen <= 212, "chosen total " + chosen + " must not exceed the owned route's 212");
    }
}
