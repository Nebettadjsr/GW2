package craft;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
 * STORY-PERF-423: the candidate (b) skip rule never changes a row. {@code on} gives the rows of {@code off}, {@code shadow}
 * counts no violation, and a tree where (b) wins is not skipped (DOMAIN_SPEC.md section 22).
 */
class CandidateBSkipEquivalenceTest {

    private static final List<CharacterCraftingProfile> ROSTER = List.of(
            new CharacterCraftingProfile("A", Map.of("Artificer", 500, "Tailor", 500)),
            new CharacterCraftingProfile("B", Map.of("Artificer", 500, "Huntsman", 500)));

    private record Tree(List<Recipe> recipes, Map<Integer, PriceQuote> tp, Map<Integer, Integer> owned,
                        Map<Integer, Integer> accountBound, Map<String, Map<Integer, Integer>> characterBound) { }

    /** @param ownedPct chance (percent) that a raw material is owned; low values leave whole trees without stock. */
    private static Tree generate(long seed, int raw, int recipeCount, int ownedPct) {
        Random rnd = new Random(seed);
        Map<Integer, PriceQuote> tp = new HashMap<>();
        Map<Integer, Integer> owned = new HashMap<>();
        Map<Integer, Integer> bound = new HashMap<>();
        Map<Integer, Integer> charBound = new HashMap<>();
        List<Integer> pool = new ArrayList<>();
        for (int i = 1; i <= raw; i++) {
            int p = 5 + rnd.nextInt(300);
            tp.put(i, new PriceQuote(p, p + 2 + p / 10));
            int roll = rnd.nextInt(100);
            if (roll < ownedPct) owned.put(i, 1 + rnd.nextInt(40));
            else if (roll < ownedPct + 3) bound.put(i, 1 + rnd.nextInt(10));
            else if (roll < ownedPct + 6) charBound.put(i, 1 + rnd.nextInt(10));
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
            int outputCount = rnd.nextInt(4) == 0 ? 1 + rnd.nextInt(3) : 1;
            recipes.add(new Recipe(n + 1, out, outputCount, 0, disc[rnd.nextInt(disc.length)], ings));
            int sell = (int) Math.max(10, cost * (60 + rnd.nextInt(90)) / 100 / outputCount);
            tp.put(out, new PriceQuote(Math.max(1, sell * 9 / 10), sell));
            if (!last) {
                pool.add(out);
                if (rnd.nextInt(100) < ownedPct / 2) owned.put(out, 1 + rnd.nextInt(10));
            }
        }
        return new Tree(recipes, tp, owned, bound, Map.of("A", charBound));
    }

    private static String describe(CraftResult r) {
        return r.craftableCount + "|" + r.profitCopper + "|" + r.totalProfitCopper + "|" + r.buyCostCopper + "|"
                + r.totalSellValueCopper + "|" + r.totalMatsSellValueCopper + "|" + new java.util.TreeMap<>(r.missingToBuy)
                + "|" + new java.util.TreeMap<>(r.missingToBuyOne) + "|" + new java.util.TreeMap<>(r.materialPurchaseCosts)
                + "|" + r.blockedReason + "|" + r.profitUnknown;
    }

    private record Outcome(Map<Integer, String> rows, PlanCapture capture) { }

    private static Outcome run(Tree t, CraftingSettings s, CandidateBSkip mode, int work) {
        CraftingPlanner planner = new CraftingPlanner();
        if (work > 0) planner = planner.withWorkLimit(work);
        Set<Integer> allowed = new HashSet<>();
        t.recipes().forEach(r -> allowed.add(r.recipeId));
        PlanCapture capture = new PlanCapture(Set.of(), r -> false, mode);
        Map<Integer, CraftResult> results = planner.evaluateAllCoordinated(t.recipes(), t.owned(), t.accountBound(),
                t.characterBound(), ROSTER, t.tp(), s, allowed, capture);
        Map<Integer, String> rows = new HashMap<>();
        results.forEach((id, r) -> rows.put(id, describe(r)));
        return new Outcome(rows, capture);
    }

    private static CraftingSettings settings(int budget, boolean sell, boolean buy, boolean daily, Set<Integer> setAside) {
        return new CraftingSettings(true, true, budget, sell, buy, daily, !setAside.isEmpty(), setAside,
                Set.of(), Set.of()).withExpertMode(true);
    }

    @Test
    void onGivesTheRowsOfOffAndShadowCountsNoViolation() {
        long seed = 4_230;
        long skippable = 0;
        long evaluated = 0;
        for (int ownedPct : new int[] {0, 2, 8, 25, 60}) {
            for (int budget : new int[] {0, 3_000, 200_000}) {
                for (int listing = 0; listing < 4; listing++) {
                    for (int daily = 0; daily < 2; daily++) {
                        Tree t = generate(seed++, 40, 90, ownedPct);
                        Set<Integer> setAside = listing == 3 ? Set.of(1, 2, 3, 1000, 1001) : Set.of();
                        CraftingSettings s = settings(budget, listing == 1, listing == 2, daily == 1, setAside);
                        Outcome off = run(t, s, CandidateBSkip.OFF, 0);
                        Outcome shadow = run(t, s, CandidateBSkip.SHADOW, 0);
                        Outcome on = run(t, s, CandidateBSkip.ON, 0);
                        assertEquals(off.rows(), shadow.rows(), "shadow changes nothing, seed " + (seed - 1));
                        assertEquals(off.rows(), on.rows(), "on equals off, seed " + (seed - 1));
                        assertEquals(0, shadow.capture().skipViolations(), "no violation, seed " + (seed - 1));
                        assertEquals(shadow.capture().skippable(), on.capture().skippable());
                        assertEquals(0, off.capture().skippable(), "off never decides");
                        assertEquals(t.recipes().size() - on.capture().skippable(), on.capture().candidatesEvaluated(),
                                "on runs (b) for every recipe the rule does not skip");
                        skippable += shadow.capture().skippable();
                        evaluated += shadow.capture().candidatesEvaluated();
                    }
                }
            }
        }
        assertTrue(skippable > 100, "the rule applies to many recipes, got " + skippable);
        assertTrue(evaluated > skippable, "and not to all of them");
    }

    @Test
    void aTightWorkBudgetStillGivesTheSameRows() {
        for (int i = 0; i < 10; i++) {
            Tree t = generate(7_000 + i, 30, 80, 5);
            CraftingSettings s = settings(200_000, false, false, false, Set.of());
            Outcome off = run(t, s, CandidateBSkip.OFF, 20 + 15 * i);
            Outcome on = run(t, s, CandidateBSkip.ON, 20 + 15 * i);
            assertEquals(off.rows(), on.rows(), "work limit " + (20 + 15 * i));
            assertEquals(0, run(t, s, CandidateBSkip.SHADOW, 20 + 15 * i).capture().skipViolations());
        }
    }

    @Test
    void aRecipeWhereOwnedFirstWinsIsNeverSkipped() {
        // Intermediate 10 is crafted from owned raw 1 (effective cost 80) but bought for 60: plan (a) buys it,
        // plan (b) crafts it from the owned stock first. The final item 20 needs the intermediate.
        List<Recipe> recipes = List.of(
                new Recipe(1, 10, 1, 0, "Artificer", List.of(new Ingredient(1, 1))),
                new Recipe(2, 20, 1, 0, "Artificer", List.of(new Ingredient(10, 1), new Ingredient(2, 1))));
        Map<Integer, PriceQuote> tp = Map.of(1, new PriceQuote(70, 80), 2, new PriceQuote(5, 6),
                10, new PriceQuote(50, 60), 20, new PriceQuote(400, 500));
        Tree t = new Tree(recipes, tp, Map.of(1, 5), Map.of(), Map.of());
        CraftingSettings s = settings(0, false, false, false, Set.of());
        Outcome off = run(t, s, CandidateBSkip.OFF, 0);
        Outcome shadow = run(t, s, CandidateBSkip.SHADOW, 0);
        Outcome on = run(t, s, CandidateBSkip.ON, 0);
        assertEquals(off.rows(), on.rows());
        assertEquals(0, shadow.capture().skippable(), "owned stock sits in both trees: nothing may be skipped");
        assertEquals(0, shadow.capture().skipViolations());
        assertEquals(2, on.capture().candidatesEvaluated(), "(b) ran for both recipes with the rule on");
    }

    @Test
    void generatedTreesIncludeRecipesWhereOwnedFirstWinsAndTheyAreNeverSkipped() {
        long won = 0;
        for (long seed = 9_000; seed < 9_060; seed++) {
            Tree t = generate(seed, 25, 70, 40);
            CraftingSettings s = settings(0, false, false, false, Set.of());
            Outcome shadow = run(t, s, CandidateBSkip.SHADOW, 0);
            won += shadow.capture().candidateBWon();
            assertEquals(0, shadow.capture().skipViolations(), "seed " + seed);
            assertEquals(run(t, s, CandidateBSkip.OFF, 0).rows(), run(t, s, CandidateBSkip.ON, 0).rows());
        }
        assertTrue(won > 0, "some generated recipe is won by (b), got " + won);
    }

    @Test
    void aBranchingGraphWhoseNoBuyPassExhaustsTheWorkBudgetIsNotSkipped() {
        // Empty inventory, 17 levels of two intermediates that each need both items of the level below and output
        // batches of 1000: plan (a) reuses the surplus and needs few attempts, but (b)'s no-buy pass cannot buy the
        // raw items and re-expands the failing branches until the shared budget is spent (WORK_LIMIT, section 30).
        List<Recipe> recipes = new ArrayList<>();
        Map<Integer, PriceQuote> tp = new HashMap<>();
        tp.put(1, new PriceQuote(5, 6));
        tp.put(2, new PriceQuote(5, 6));
        int id = 1;
        for (int level = 1; level <= 17; level++) {
            for (int side = 0; side < 2; side++) {
                int out = level * 10 + side;
                int below = (level - 1) * 10;
                List<Ingredient> ings = level == 1
                        ? List.of(new Ingredient(1, 1), new Ingredient(2, 1))
                        : List.of(new Ingredient(below, 1), new Ingredient(below + 1, 1));
                recipes.add(new Recipe(id++, out, 1000, 0, "Artificer", ings));
                tp.put(out, new PriceQuote(1, 2));
            }
        }
        recipes.add(new Recipe(id, 999_999, 1, 0, "Artificer",
                List.of(new Ingredient(170, 1), new Ingredient(171, 1))));
        tp.put(999_999, new PriceQuote(900_000, 1_000_000));
        Tree t = new Tree(recipes, tp, Map.of(), Map.of(), Map.of());
        CraftingSettings s = settings(0, false, false, false, Set.of());
        Outcome off = run(t, s, CandidateBSkip.OFF, 0);
        Outcome shadow = run(t, s, CandidateBSkip.SHADOW, 0);
        Outcome on = run(t, s, CandidateBSkip.ON, 0);
        assertEquals(off.rows(), shadow.rows());
        assertEquals(off.rows(), on.rows(), "on == off including the limitation status");
        assertEquals(0, shadow.capture().skipViolations());
        assertTrue(shadow.capture().skippable() < recipes.size(), "the deep recipes are not skippable");
        assertTrue(off.rows().get(recipes.size()).contains("WORK_LIMIT"), "the full path reports the work limit");
    }

    /** Intermediate 10 (recipe 1) from owned raw 1; final recipe 2 needs it plus raw 2. Raw 1 and 2 are owned once; raw 1 sells for {@code rawSell}. */
    private static Tree candidateATree(int rawSell, int intermediateBuy) {
        List<Recipe> recipes = List.of(
                new Recipe(1, 10, 1, 0, "Artificer", List.of(new Ingredient(1, 1))),
                new Recipe(2, 20, 1, 0, "Artificer", List.of(new Ingredient(10, 1), new Ingredient(2, 1))));
        Map<Integer, PriceQuote> tp = Map.of(1, new PriceQuote(rawSell, rawSell), 2, new PriceQuote(1, 1),
                10, new PriceQuote(intermediateBuy, intermediateBuy + 1), 20, new PriceQuote(10_000, 10_000));
        return new Tree(recipes, tp, Map.of(1, 1, 2, 1), Map.of(), Map.of());
    }

    @Test
    void candidateACountersReportWhereTheCheapestRouteWinsAndWhereOwnedFirstWins() {
        CraftingSettings s = settings(0, true, true, false, Set.of());
        // Buying intermediate 10 for 30 beats crafting it from raw 1 (worth 5,000): (a) wins recipe 2.
        PlanCapture.SimCounts aWins = run(candidateATree(5_000, 30), s, CandidateBSkip.OFF, 0).capture().simCounts();
        assertEquals(1, aWins.aWon());
        // (b) consumes raw 1 (4,250 after the 15% fee) where (a) buys 10 for 30.
        assertEquals(4_220, aWins.aGainSum());
        assertEquals(4_220, aWins.aGainMax());
        assertEquals(0, aWins.aFewerCrafts());
        // Raw 1 is nearly worthless, buying 10 for 5,000 is not: (b) crafts from stock and wins.
        PlanCapture.SimCounts bWins = run(candidateATree(1, 5_000), s, CandidateBSkip.OFF, 0).capture().simCounts();
        assertEquals(0, bWins.aWon());
        assertEquals(0, bWins.aGainSum());
        assertEquals(0, bWins.aGainMax());
        assertEquals(0, bWins.aFewerCrafts());
    }

    private static CraftingSettings ownMaterials(boolean allowBuy, int budget) {
        return new CraftingSettings(true, allowBuy, budget, true, false, false).withExpertMode(true);
    }

    private static CraftResult finalRow(Tree t, CraftingSettings s) {
        CraftingPlanner planner = new CraftingPlanner();
        Set<Integer> allowed = new HashSet<>();
        t.recipes().forEach(r -> allowed.add(r.recipeId));
        return planner.evaluateAllCoordinated(t.recipes(), t.owned(), t.accountBound(), t.characterBound(), ROSTER,
                t.tp(), s, allowed, new PlanCapture(Set.of(), r -> false)).get(2);
    }

    /** As {@link #candidateATree} with 5 units of raw 1 and 2 owned and raw 1 worth 8,000. */
    private static Tree stockTree(int rawSell) {
        Tree base = candidateATree(rawSell, 30);
        return new Tree(base.recipes(), base.tp(), Map.of(1, 5, 2, 5), Map.of(), Map.of());
    }

    @Test
    void ownedFirstWinsWithMoreCraftsEvenWhenPerCraftHasMoreProfit() {
        // Max buy 60 buys two intermediates (a): 2 crafts, high profit as raw 1 stays unsold. (b) crafts 5 from stock.
        Tree t = stockTree(8_000);
        PlanCapture capture = run(t, ownMaterials(true, 60), CandidateBSkip.OFF, 0).capture();
        CraftResult buying = finalRow(t, ownMaterials(true, 60));
        CraftResult noBuy = finalRow(t, ownMaterials(false, 60));
        assertEquals(5, noBuy.craftableCount);
        assertTrue(buying.craftableCount >= 5, "(b) is selected: the stock allows 5 crafts, got " + buying.craftableCount);
        assertEquals(0, capture.simCounts().aWon(), "(a) with fewer crafts is not selected");
        assertEquals(0, capture.simCounts().aFewerCrafts());
        assertEquals(0, capture.simCounts().aTop().size());
    }

    @Test
    void perCraftStaysSelectedWithTheSameCraftsAndMoreProfit() {
        // Max buy is high enough for (a) to buy every intermediate: same crafts as (b), (a) has the higher profit.
        Tree t = stockTree(5_000);
        PlanCapture.SimCounts counts = run(t, ownMaterials(true, 10_000), CandidateBSkip.OFF, 0).capture().simCounts();
        // (a) and (b) both buy beyond the 5 owned crafts, so they reach the same count, which is at least the stock's.
        assertTrue(finalRow(t, ownMaterials(true, 10_000)).craftableCount >= 5);
        assertEquals(1, counts.aWon());
        assertEquals(List.of("2:" + counts.aGainMax()), counts.aTop());
    }

    @Test
    void buyingNeverShowsFewerCraftsThanOwnedStockWithoutBuying() {
        long compared = 0;
        for (long seed = 11_000; seed < 11_150; seed++) {
            Tree t = generate(seed, 25, 70, 40);
            for (int budget : new int[] {0, 300, 3_000, 200_000}) {
                Outcome buying = run(t, ownMaterials(true, budget), CandidateBSkip.SHADOW, 0);
                Outcome noBuy = run(t, ownMaterials(false, budget), CandidateBSkip.SHADOW, 0);
                assertEquals(0, buying.capture().simCounts().aFewerCrafts(), "seed " + seed + " budget " + budget);
                for (Map.Entry<Integer, String> row : buying.rows().entrySet()) {
                    int withBuying = Integer.parseInt(row.getValue().split("\\|")[0]);
                    int without = Integer.parseInt(noBuy.rows().get(row.getKey()).split("\\|")[0]);
                    assertTrue(withBuying >= without,
                            "recipe " + row.getKey() + " seed " + seed + " budget " + budget + ": " + withBuying + " < " + without);
                    compared++;
                }
            }
        }
        assertTrue(compared > 1_000, "compared " + compared);
    }

    @Test
    void defaultOwnedFirstNeverShowsFewerCraftsThanOwnedStockWithoutBuying() {
        long compared = 0;
        for (long seed = 11_000; seed < 11_060; seed++) {
            Tree t = generate(seed, 25, 70, 40);
            for (int budget : new int[] {0, 300, 3_000, 200_000}) {
                Outcome buying = run(t, ownMaterials(true, budget).withExpertMode(false), CandidateBSkip.SHADOW, 0);
                Outcome noBuy = run(t, ownMaterials(false, budget), CandidateBSkip.SHADOW, 0);
                for (Map.Entry<Integer, String> row : buying.rows().entrySet()) {
                    int withBuying = Integer.parseInt(row.getValue().split("\\|")[0]);
                    int without = Integer.parseInt(noBuy.rows().get(row.getKey()).split("\\|")[0]);
                    assertTrue(withBuying >= without, "recipe " + row.getKey() + " seed " + seed + " budget " + budget);
                    compared++;
                }
            }
        }
        assertTrue(compared > 500, "compared " + compared);
    }

    @Test
    void topGainsAreBoundedSortedByGainThenRecipeIdAndFormatTheLogLine() {
        PlanCapture capture = new PlanCapture(Set.of(), r -> false);
        for (int id = 1; id <= 15; id++) capture.candidateAWon(100 - id, id % 3 == 0 ? 50 : 10 * id);
        List<String> top = capture.topGains();
        assertEquals(10, top.size());
        assertEquals(List.of("86:140", "87:130", "89:110", "90:100", "92:80", "93:70", "85:50", "88:50", "91:50", "94:50"),
                top);
        assertEquals("profit candA top=86:140,87:130", PlanCapture.topGainsLogLine(List.of("86:140", "87:130")));
        assertEquals(top, capture.simCounts().aTop());
    }

    @Test
    void parsesTheConfigurationValues() {
        assertEquals(CandidateBSkip.SHADOW, CandidateBSkip.parse(null));
        assertEquals(CandidateBSkip.OFF, CandidateBSkip.parse("off"));
        assertEquals(CandidateBSkip.SHADOW, CandidateBSkip.parse(" Shadow "));
        assertEquals(CandidateBSkip.ON, CandidateBSkip.parse("ON"));
        assertThrows(IllegalArgumentException.class, () -> CandidateBSkip.parse("maybe"));
    }
}
