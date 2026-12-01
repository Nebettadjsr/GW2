package craft;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * STORY-DOM-027: the depth step must be handed the same plan the row reports; a vendor purchase is never a TP book.
 */
class DepthCaptureVendorRouteTest {
    private static final int OUT = 100;
    private static final int TP_ITEM = 300;
    private static final int VENDOR_ITEM = 400;
    private static final List<CharacterCraftingProfile> ROSTER = List.of(
            new CharacterCraftingProfile("A", Map.of("Chef", 500)));

    @Test
    void capturedPlanMatchesRowAndNeedsNoBookForVendorItem() {
        Recipe root = new Recipe(1, OUT, 1, 0, "Chef", List.of(new Ingredient(TP_ITEM, 1), new Ingredient(VENDOR_ITEM, 1)));
        Recipe vendor = Recipe.vendor(-1, VENDOR_ITEM, 1, List.of(), 5);
        List<Recipe> recipes = List.of(root, vendor);
        Set<Integer> allowed = Set.of(1, -1);
        Map<Integer, PriceQuote> tp = Map.of(OUT, new PriceQuote(1000, 1000), TP_ITEM, new PriceQuote(50, 50));
        CraftingSettings settings = new CraftingSettings(true, true, 5000, false, false, false).withMysticForge(true);
        Map<Integer, Integer> owned = Map.of(TP_ITEM, 2);
        CraftingPlanner planner = new CraftingPlanner();

        CraftResult row = planner.evaluateOneCoordinated(root, recipes, owned, Map.of(), Map.of(), ROSTER, tp,
                settings, allowed);
        CraftingPlanner.AcceptedCrafts crafts = planner.captureAcceptedCoordinated(recipes, owned, Map.of(),
                Map.of(), ROSTER, tp, settings, allowed, Set.of(1)).get(1);

        assertTrue(row.craftableCount > 2, "fixture buys beyond the owned stock");
        assertEquals(row.craftableCount, crafts.crafts().size(), "the depth step replays the row's plan");
        Set<Integer> needed = OrderBookDepthPlanner.neededItemIds(root, crafts.crafts(), settings);
        assertEquals(Set.of(OUT, TP_ITEM), needed, "the vendor item has no order book");
    }
}
