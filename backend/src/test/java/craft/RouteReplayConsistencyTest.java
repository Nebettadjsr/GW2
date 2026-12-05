package craft;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * STORY-DOM-026 rework: a replay of a selected result runs the candidate the full plan selected (no second
 * comparison on a shorter horizon), and work exhaustion in either candidate marks the selected result WORK_LIMIT.
 */
class RouteReplayConsistencyTest {
    private static final int OUT = 100;
    private static final int MID = 200;
    private static final int RAW = 300;
    private static final List<CharacterCraftingProfile> ROSTER = List.of(
            new CharacterCraftingProfile("A", Map.of("Chef", 500)));

    private static long boughtUnits(CraftTraceNode n) {
        return n.boughtQuantity() + n.children().stream().mapToLong(RouteReplayConsistencyTest::boughtUnits).sum();
    }

    @Test
    void explanationReplaysTheRouteTheRowSelected() {
        Recipe root = new Recipe(1, OUT, 1, 0, "Chef", List.of(new Ingredient(MID, 1), new Ingredient(RAW, 1)));
        Recipe mid = new Recipe(2, MID, 1, 0, "Chef", List.of(new Ingredient(RAW, 5)));
        List<Recipe> recipes = List.of(root, mid);
        Set<Integer> allowed = Set.of(1, 2);
        Map<Integer, PriceQuote> tp = Map.of(OUT, new PriceQuote(10, 10), MID, new PriceQuote(60, 60),
                RAW, new PriceQuote(50, 50));
        CraftingSettings settings = new CraftingSettings(true, true, 600, false, false, false).withExpertMode(true);
        Map<Integer, Integer> owned = Map.of(RAW, 6);

        CraftResult row = new CraftingPlanner().evaluateOneCoordinated(root, recipes, owned, Map.of(), Map.of(),
                ROSTER, tp, settings, allowed);
        SingleCraftExplanation explanation = new SingleCraftExplainer().explainCoordinatedResult(root, recipes,
                owned, Map.of(), Map.of(), ROSTER, tp, settings, allowed, row.craftableCount);

        assertEquals(6, row.craftableCount);
        long rowUnits = row.missingToBuy.values().stream().mapToLong(Integer::longValue).sum();
        assertEquals(rowUnits, boughtUnits(explanation.root()), "row and explanation report the same purchases");
    }

    @Test
    void discoveryRowAndExplanationBothSelectOverOneCraft() {
        // One root needs one MID; MID yields five from five owned RAW (212c opportunity) but is sold at 60c.
        Recipe root = new Recipe(1, OUT, 1, 0, "Chef", List.of(new Ingredient(MID, 1)));
        Recipe mid = new Recipe(2, MID, 5, 0, "Chef", List.of(new Ingredient(RAW, 5)));
        List<Recipe> recipes = List.of(root, mid);
        Set<Integer> allowed = Set.of(1, 2);
        Map<Integer, PriceQuote> tp = Map.of(OUT, new PriceQuote(1000, 1000), MID, new PriceQuote(60, 60),
                RAW, new PriceQuote(50, 50));
        CraftingSettings settings = new CraftingSettings(true, true, 600, false, false, false).withExpertMode(true);
        Map<Integer, Integer> owned = Map.of(RAW, 5);

        CraftResult row = new CraftingPlanner().evaluateSingleCraft(root, recipes, owned, Map.of(), tp, settings, allowed);
        SingleCraftExplanation explanation = new SingleCraftExplainer().explainIndividual(root, recipes, owned,
                Map.of(), tp, settings, allowed);

        assertEquals(1, row.missingToBuy.getOrDefault(MID, 0), "the Discovery row buys MID");
        assertEquals(1, boughtUnits(explanation.root()), "the Discovery explanation buys MID as well");
    }

    @Test
    void ownedFirstWinnerExhaustingTheSharedBudgetIsReportedAsWorkLimit() {
        // One owned, unpriced material; the root consumes it. A tiny work limit is refused during the second
        // candidate, which must still mark the returned result limited.
        Recipe root = new Recipe(1, OUT, 1, 0, "Chef", List.of(new Ingredient(RAW, 1)));
        Map<Integer, PriceQuote> tp = Map.of(OUT, new PriceQuote(1000, 1000));
        CraftingSettings settings = new CraftingSettings(true, true, 100_000, false, false, false).withExpertMode(true);
        CraftResult row = new CraftingPlanner().withWorkLimit(2).evaluateOneCoordinated(root, List.of(root),
                Map.of(RAW, 5), Map.of(), Map.of(), ROSTER, tp, settings, Set.of(1));
        assertEquals(BlockedReason.WORK_LIMIT, row.blockedReason);
        assertTrue(row.craftableCount >= 1, "the accepted prefix is kept");
    }

    @Test
    void replayOfAWorkLimitedSelectionStaysWorkLimited() {
        // Root consumes one MID; one MID is owned, MID is bought at 100c, budget 60c, work limit 4.
        Recipe root = new Recipe(1, OUT, 1, 0, "Chef", List.of(new Ingredient(MID, 1)));
        Map<Integer, PriceQuote> tp = Map.of(OUT, new PriceQuote(1000, 1000), MID, new PriceQuote(100, 100));
        CraftingSettings settings = new CraftingSettings(true, true, 60, false, false, false).withExpertMode(true);
        CraftingPlanner planner = new CraftingPlanner().withWorkLimit(4);
        CraftResult row = planner.evaluateOneCoordinated(root, List.of(root), Map.of(MID, 1), Map.of(), Map.of(),
                ROSTER, tp, settings, Set.of(1));
        CraftResult replay = planner.evaluateLimitedCoordinated(root, List.of(root), Map.of(MID, 1), Map.of(),
                Map.of(), ROSTER, tp, settings, Set.of(1), row.craftableCount);
        assertEquals(BlockedReason.WORK_LIMIT, row.blockedReason);
        assertEquals(BlockedReason.WORK_LIMIT, replay.blockedReason);
    }

    @Test
    void defaultModeReplayOfAWorkLimitedSelectionStaysWorkLimited() {
        Recipe root = new Recipe(1, OUT, 1, 0, "Chef", List.of(new Ingredient(MID, 1)));
        Map<Integer, PriceQuote> tp = Map.of(OUT, new PriceQuote(1000, 1000), MID, new PriceQuote(100, 100));
        CraftingSettings settings = new CraftingSettings(true, true, 60, false, false, false);
        CraftingPlanner planner = new CraftingPlanner().withWorkLimit(4);
        CraftResult row = planner.evaluateOneCoordinated(root, List.of(root), Map.of(MID, 1), Map.of(), Map.of(),
                ROSTER, tp, settings, Set.of(1));
        CraftResult replay = planner.evaluateLimitedCoordinated(root, List.of(root), Map.of(MID, 1), Map.of(),
                Map.of(), ROSTER, tp, settings, Set.of(1), row.craftableCount);
        assertEquals(BlockedReason.WORK_LIMIT, row.blockedReason);
        assertEquals(BlockedReason.WORK_LIMIT, replay.blockedReason, "the replay keeps the selection's limit");
    }

    @Test
    void lossRowWithZeroCraftOwnedFirstKeepsThePerCraftPrefix() {
        // Output sells for 10c, the input is quoted 50c and five are owned: a loss row. With a work limit of 2 the
        // owned-first candidate accepts nothing; its zero profit must not displace the accepted per-craft crafts.
        Recipe root = new Recipe(1, OUT, 1, 0, "Chef", List.of(new Ingredient(RAW, 1)));
        Map<Integer, PriceQuote> tp = Map.of(OUT, new PriceQuote(10, 10), RAW, new PriceQuote(50, 50));
        CraftingSettings settings = new CraftingSettings(true, true, 100_000, false, false, false).withExpertMode(true);
        CraftResult row = new CraftingPlanner().withWorkLimit(2).evaluateOneCoordinated(root, List.of(root),
                Map.of(RAW, 5), Map.of(), Map.of(), ROSTER, tp, settings, Set.of(1));
        assertTrue(row.craftableCount >= 1, "accepted crafts are not discarded for a zero-craft candidate");
        assertEquals(BlockedReason.WORK_LIMIT, row.blockedReason);
    }

    @Test
    void lossRowKeepsItsNegativeTotalInsteadOfZeroCrafts() {
        Recipe root = new Recipe(1, OUT, 1, 0, "Chef", List.of(new Ingredient(RAW, 1)));
        Map<Integer, PriceQuote> tp = Map.of(OUT, new PriceQuote(10, 10), RAW, new PriceQuote(50, 50));
        CraftingSettings settings = new CraftingSettings(true, true, 100_000, false, false, false).withExpertMode(true);
        CraftResult row = new CraftingPlanner().evaluateOneCoordinated(root, List.of(root), Map.of(RAW, 5),
                Map.of(), Map.of(), ROSTER, tp, settings, Set.of(1));
        assertTrue(row.craftableCount > 0, "a loss row still shows what can be made");
    }
}
