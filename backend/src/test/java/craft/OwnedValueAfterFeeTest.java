package craft;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static craft.CraftTestFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * STORY-DOM-025 / DOMAIN_SPEC.md sections 11, 22 and 25: an owned material valued by its own TP sell
 * quote costs the quote less the 15% fee, and the planner has no owned-first pass.
 */
class OwnedValueAfterFeeTest {
    private static final int OUT = 100;
    private static final int MID = 200;
    private static final int RAW = 300;
    private static final CraftingSettings OWN_ONLY = new CraftingSettings(true, false, 0, false, false, false);
    private static final CraftingSettings OWN_AND_BUY = new CraftingSettings(true, true, 100_000, false, false, false).withExpertMode(true);

    private static ResolvedNeed resolveOwned(int quote, int units) {
        Recipe root = recipe(1, OUT, List.of(ingredient(RAW, units)));
        var ctx = context(Map.of(OUT, List.of(root)), Map.of(RAW, quote(quote, quote)), OWN_ONLY, Set.of(1));
        return new CraftingResolver().resolveOneCraft(root, ctx, new PlanState(Map.of(RAW, units))).getRoot();
    }

    @Test
    void tenOwnedUnitsAtEightyCopperCostSixHundredEightyAfterTheFee() {
        ResolvedNeed root = resolveOwned(80, 10);
        assertEquals(680, root.getOpportunityCostCopper(), "10 x 80 = 800 gross, less the 15% fee");
    }

    @Test
    void oddQuoteRoundsCumulativelyNeverUpPerUnit() {
        // Per unit 3c -> 0.45c fee rounds to 0, so per-unit rounding would give 7 x 3 = 21.
        // The 21c total carries a 3c fee (3.15 rounded), so the cost is 18.
        assertEquals(18, resolveOwned(3, 7).getOpportunityCostCopper());
    }

    @Test
    void ownedIntermediateIsBoughtAtSixtyInsteadOfCraftedFromOwnedMaterialsWorthEightyEffectiveSixtyEight() {
        Recipe root = recipe(1, OUT, List.of(ingredient(MID, 1)));
        Recipe mid = recipe(2, MID, List.of(ingredient(RAW, 1)));
        var ctx = context(Map.of(OUT, List.of(root), MID, List.of(mid)),
                Map.of(OUT, quote(1000, 1000), MID, quote(60, 60), RAW, quote(80, 80)),
                OWN_AND_BUY, Set.of(1, 2));

        RecipeSimulationResult result = new RecipeSimulator(new CraftingResolver(), true)
                .simulateRecipe(root, ctx, new PlanState(Map.of(RAW, 1)));

        assertEquals(1, result.getCraftCount());
        assertEquals(60, result.getBuyCostTotal(), "bought at 60, cheaper than crafting from owned value 68");
        assertEquals(0, result.getOpportunityCostTotal(), "the owned material is left alone");
    }

    @Test
    void ownedStockOfTheRequestedItemItselfIsUsedBeforeBuyingIt() {
        Recipe root = recipe(1, OUT, List.of(ingredient(MID, 1)));
        Recipe mid = recipe(2, MID, List.of(ingredient(RAW, 1)));
        var ctx = context(Map.of(OUT, List.of(root), MID, List.of(mid)),
                Map.of(OUT, quote(1000, 1000), MID, quote(60, 60), RAW, quote(80, 80)),
                OWN_AND_BUY, Set.of(1, 2));

        RecipeSimulationResult result = new RecipeSimulator(new CraftingResolver(), true)
                .simulateRecipe(root, ctx, new PlanState(Map.of(MID, 1, RAW, 1)));

        assertEquals(0, result.getBuyCostTotal());
        assertEquals(51, result.getOpportunityCostTotal(), "owned item at 60c less the 15% fee");
    }
}
