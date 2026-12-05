package craft;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * STORY-PERF-421 AC2/AC3: the depth step that takes the accepted crafts and the selected plan from the planning pass
 * gives, row by row, exactly what the previous implementation (a second capture simulation plus a replay that selects
 * the plan again) gave. The previous path stays here as the reference.
 */
class DepthPlanReuseEquivalenceTest {

    private static final List<CharacterCraftingProfile> ROSTER = List.of(
            new CharacterCraftingProfile("A", Map.of("Artificer", 500, "Tailor", 500)),
            new CharacterCraftingProfile("B", Map.of("Artificer", 500, "Huntsman", 500)));

    private record Tree(List<Recipe> recipes, Map<Integer, PriceQuote> tp, Map<Integer, Integer> owned) { }

    private static Tree generate(long seed, int raw, int recipeCount) {
        Random rnd = new Random(seed);
        Map<Integer, PriceQuote> tp = new HashMap<>();
        Map<Integer, Integer> owned = new HashMap<>();
        List<Integer> pool = new ArrayList<>();
        for (int i = 1; i <= raw; i++) {
            int p = 5 + rnd.nextInt(300);
            tp.put(i, new PriceQuote(p, p + 2 + p / 10));
            if (rnd.nextInt(100) < 50) owned.put(i, 1 + rnd.nextInt(40));
            pool.add(i);
        }
        String[] disc = {"Artificer", "Tailor", "Huntsman"};
        List<Recipe> recipes = new ArrayList<>();
        int inter = recipeCount * 4 / 10;
        for (int n = 0; n < recipeCount; n++) {
            boolean last = n >= inter;
            int out = last ? 100_000 + n : 1000 + n;
            List<Ingredient> ings = new ArrayList<>();
            Set<Integer> used = new HashSet<>();
            long cost = 0;
            int cnt = 2 + rnd.nextInt(3);
            for (int k = 0; k < cnt; k++) {
                int item = pool.get(rnd.nextInt(pool.size()));
                if (!used.add(item)) continue;
                int q = 1 + rnd.nextInt(5);
                ings.add(new Ingredient(item, q));
                cost += (long) tp.get(item).buyUnit * q;
            }
            int outputCount = rnd.nextInt(4) == 0 ? 1 + rnd.nextInt(3) : 1; // multi-output
            recipes.add(new Recipe(n + 1, out, outputCount, 0, disc[rnd.nextInt(disc.length)], ings));
            int sell = (int) Math.max(10, cost * (60 + rnd.nextInt(90)) / 100 / outputCount);
            tp.put(out, new PriceQuote(Math.max(1, sell * 9 / 10), sell));
            if (!last) {
                pool.add(out);
                if (rnd.nextInt(100) < 25) owned.put(out, 1 + rnd.nextInt(10));
            }
        }
        return new Tree(recipes, tp, owned);
    }

    private static OrderBook book(PriceQuote q) {
        int sell = q.sellUnit == null ? 100 : q.sellUnit;
        int buy = q.buyUnit == null ? 90 : q.buyUnit;
        List<OrderBook.Level> sells = new ArrayList<>();
        List<OrderBook.Level> buys = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            sells.add(new OrderBook.Level(sell + i * Math.max(1, sell / 20), 15L * (i + 1)));
            buys.add(new OrderBook.Level(Math.max(1, buy - i * Math.max(1, buy / 20)), 15L * (i + 1)));
        }
        return new OrderBook(sells, buys);
    }

    private static boolean eligible(CraftResult r) {
        return r.craftableCount > 0 && !r.profitUnknown && (r.totalProfitCopper > 0 || r.profitCopper > 0);
    }

    private static String describe(CraftResult r) {
        return r.craftableCount + "|" + r.profitCopper + "|" + r.totalProfitCopper + "|" + r.buyCostCopper + "|"
                + r.totalSellValueCopper + "|" + r.totalMatsSellValueCopper + "|" + new java.util.TreeMap<>(r.missingToBuy)
                + "|" + new java.util.TreeMap<>(r.missingToBuyOne) + "|" + new java.util.TreeMap<>(r.materialPurchaseCosts)
                + "|" + r.blockedReason + "|" + r.orderBook;
    }

    /** Runs both depth paths over {@code tree}; returns the number of compared rows and the capture counts. */
    private static int[] compare(Tree tree, CraftingSettings s, int work) {
        CraftingPlanner planner = new CraftingPlanner();
        if (work > 0) planner = planner.withWorkLimit(work);
        Set<Integer> allowed = new HashSet<>();
        Set<Integer> ids = new HashSet<>();
        Map<Integer, Recipe> byId = new HashMap<>();
        for (Recipe r : tree.recipes()) { allowed.add(r.recipeId); ids.add(r.recipeId); byId.put(r.recipeId, r); }

        PlanCapture capture = new PlanCapture(ids, DepthPlanReuseEquivalenceTest::eligible);
        Map<Integer, CraftResult> unit = planner.evaluateAllCoordinated(tree.recipes(), tree.owned(), Map.of(), Map.of(),
                ROSTER, tree.tp(), s, allowed, capture);
        Map<Integer, CraftResult> plain = planner.evaluateAllCoordinated(tree.recipes(), tree.owned(), Map.of(), Map.of(),
                ROSTER, tree.tp(), s, allowed);
        for (Integer id : ids) assertEquals(describe(plain.get(id)), describe(unit.get(id)), "capturing pass changes nothing");

        Set<Integer> eligible = new HashSet<>();
        unit.forEach((id, r) -> { if (eligible(r)) eligible.add(id); });
        assertEquals(eligible, capture.captured().keySet(), "exactly the eligible rows are kept");
        Map<Integer, CraftingPlanner.AcceptedCrafts> old = planner.captureAcceptedCoordinated(tree.recipes(),
                tree.owned(), Map.of(), Map.of(), ROSTER, tree.tp(), s, allowed, eligible);

        int compared = 0;
        int mismatches = 0;
        // STORY-PERF-424: one context (recipe index built once) serves every depth row.
        PlannerContext shared = planner.coordinatedContext(tree.recipes(), tree.tp(), s, allowed, ROSTER);
        for (Integer id : eligible) {
            CraftingPlanner.AcceptedCrafts a = old.get(id);
            CraftingPlanner.AcceptedCrafts b = capture.captured().get(id);
            if (a == null || b == null || a.crafts().size() != unit.get(id).craftableCount
                    || b.crafts().size() != unit.get(id).craftableCount) {
                // AC-OB-3: a capture that disagrees with the row is detected on both paths alike.
                assertEquals(a == null || a.crafts().size() != unit.get(id).craftableCount,
                        b == null || b.crafts().size() != unit.get(id).craftableCount, "mismatch detection agrees");
                mismatches++;
                continue;
            }
            assertEquals(a.crafts().size(), b.crafts().size(), "craft count of row " + id);
            assertEquals(a.reusedSeedAfterCraft(), b.reusedSeedAfterCraft());
            Recipe recipe = byId.get(id);
            Set<Integer> needA = OrderBookDepthPlanner.neededItemIds(recipe, a.crafts(), s);
            assertEquals(needA, OrderBookDepthPlanner.neededItemIds(recipe, b.crafts(), s), "books needed by " + id);
            Map<Integer, OrderBook> books = new HashMap<>();
            for (Integer item : needA) books.put(item, book(tree.tp().get(item)));
            DepthPlan planA = OrderBookDepthPlanner.plan(recipe, a.crafts(), a.reusedSeedAfterCraft(), books, tree.tp(), s, unit.get(id));
            DepthPlan planB = OrderBookDepthPlanner.plan(recipe, b.crafts(), b.reusedSeedAfterCraft(), books, tree.tp(), s, unit.get(id));
            assertEquals(planA, planB, "depth plan of " + id);
            if (planA.plannedCount() == 0) continue;
            CraftResult before = planner.evaluateLimitedCoordinated(recipe, tree.recipes(), tree.owned(), Map.of(), Map.of(),
                    ROSTER, tree.tp(), s, allowed, planA.plannedCount());
            CraftResult after = planner.evaluateLimitedCoordinated(recipe, tree.recipes(), tree.owned(), Map.of(), Map.of(),
                    ROSTER, tree.tp(), s, allowed, planB.plannedCount(), b);
            assertEquals(describe(before), describe(after), "depth result of row " + id);
            CraftResult viaShared = planner.evaluateLimitedCoordinated(recipe, shared, tree.owned(), Map.of(), Map.of(),
                    planB.plannedCount(), b);
            assertEquals(describe(before), describe(viaShared), "shared-context depth result of row " + id);
            CraftResult viaSharedNoPlan = planner.evaluateLimitedCoordinated(recipe, shared, tree.owned(), Map.of(), Map.of(),
                    planA.plannedCount(), null);
            assertEquals(describe(before), describe(viaSharedNoPlan), "shared-context replay without plan, row " + id);
            compared++;
        }
        return new int[] {compared, mismatches, (int) capture.candidatesEvaluated(), (int) capture.candidateBWon()};
    }

    @Test
    void depthResultsEqualThePreviousImplementationAcrossGeneratedTrees() {
        int compared = 0;
        int evaluated = 0;
        int won = 0;
        long seed = 421;
        for (int own = 0; own < 2; own++) {
            for (int buy = 0; buy < 2; buy++) {
                for (int daily = 0; daily < 2; daily++) {
                    for (int listing = 0; listing < 3; listing++) {
                        boolean sellListing = listing == 1;
                        boolean buyListing = listing == 2;
                        for (int budget : new int[] {0, 3_000, 200_000}) {
                            CraftingSettings s = new CraftingSettings(own == 1, buy == 1, budget, sellListing, buyListing, daily == 1).withExpertMode(true);
                            int[] r = compare(generate(seed++, 40, 90), s, 0);
                            compared += r[0];
                            evaluated += r[2];
                            won += r[3];
                        }
                    }
                }
            }
        }
        assertTrue(compared > 100, "the generated trees exercise many depth rows, got " + compared);
        assertTrue(evaluated > 0, "candidates were compared");
        assertTrue(won <= evaluated);
    }

    @Test
    void exhaustedWorkBudgetKeepsTheSelectedPlanLimitForTheReplay() {
        CraftingSettings s = new CraftingSettings(true, true, 200_000, false, false, false).withExpertMode(true);
        int compared = 0;
        for (int i = 0; i < 6; i++) {
            compared += compare(generate(9_000 + i, 30, 80), s, 25 + 10 * i)[0];
        }
        assertTrue(compared > 0, "rows still reach depth under a tight work limit");
    }

    @Test
    void candidateBCountsOnlyRecipesWhereBothCandidatesRan() {
        Tree tree = generate(77, 40, 90);
        Set<Integer> allowed = new HashSet<>();
        tree.recipes().forEach(r -> allowed.add(r.recipeId));
        PlanCapture none = new PlanCapture(Set.of(), r -> false);
        new CraftingPlanner().evaluateAllCoordinated(tree.recipes(), tree.owned(), Map.of(), Map.of(), ROSTER, tree.tp(),
                new CraftingSettings(true, false, 0, false, false, false), allowed, none);
        assertEquals(0, none.candidatesEvaluated(), "no buying: candidate (b) is never evaluated");
        PlanCapture both = new PlanCapture(Set.of(), r -> false);
        new CraftingPlanner().evaluateAllCoordinated(tree.recipes(), tree.owned(), Map.of(), Map.of(), ROSTER, tree.tp(),
                new CraftingSettings(true, true, 200_000, false, false, false).withExpertMode(true), allowed, both);
        assertEquals(tree.recipes().size(), both.candidatesEvaluated(), "every recipe compares (a) and (b)");
        assertTrue(both.candidateBWon() <= both.candidatesEvaluated());
    }

    @Test
    void simulationCountsAreConsistentPerCandidateAndSum() {
        Tree tree = generate(77, 40, 90);
        Set<Integer> allowed = new HashSet<>();
        tree.recipes().forEach(r -> allowed.add(r.recipeId));
        PlanCapture noBuy = new PlanCapture(Set.of(), r -> false);
        new CraftingPlanner().evaluateAllCoordinated(tree.recipes(), tree.owned(), Map.of(), Map.of(), ROSTER, tree.tp(),
                new CraftingSettings(true, false, 0, false, false, false), allowed, noBuy);
        PlanCapture.SimCounts n = noBuy.simCounts();
        assertEquals(tree.recipes().size(), n.simsA(), "without buying only (a) runs, once per recipe");
        assertEquals(0, n.simsB());
        assertEquals(0, n.retries());

        PlanCapture both = new PlanCapture(Set.of(), r -> false);
        new CraftingPlanner().evaluateAllCoordinated(tree.recipes(), tree.owned(), Map.of(), Map.of(), ROSTER, tree.tp(),
                new CraftingSettings(true, true, 200_000, false, false, false).withExpertMode(true), allowed, both);
        PlanCapture.SimCounts c = both.simCounts();
        assertEquals(tree.recipes().size(), c.simsA());
        assertEquals(tree.recipes().size(), c.simsB());
        assertEquals(c.simsA() + c.simsB() + c.retries(), c.total());
        assertTrue(c.nanosA() > 0 && c.nanosB() > 0, "candidate wall times are summed");
    }

    @Test
    void withoutExpertModeOnlyCandidateBIsSimulated() {
        Tree tree = generate(77, 40, 90);
        Set<Integer> allowed = new HashSet<>();
        tree.recipes().forEach(r -> allowed.add(r.recipeId));
        PlanCapture capture = new PlanCapture(Set.of(), r -> false);
        new CraftingPlanner().evaluateAllCoordinated(tree.recipes(), tree.owned(), Map.of(), Map.of(), ROSTER, tree.tp(),
                new CraftingSettings(true, true, 200_000, false, false, false), allowed, capture);
        PlanCapture.SimCounts c = capture.simCounts();
        assertEquals(0, c.simsA(), "candidate (a) is not simulated");
        assertEquals(tree.recipes().size(), c.simsB(), "candidate (b) runs once per recipe");
        assertEquals(0, capture.candidatesEvaluated());
    }
}
