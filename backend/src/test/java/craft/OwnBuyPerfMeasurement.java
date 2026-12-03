package craft;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ForkJoinPool;
import java.util.function.Supplier;

/**
 * Manual measurement tool for STORY-PERF-416 (docs/archive/investigations/PERF_OWN_BUY_2026-12-02.md). Its name does not
 * end in {@code Test}, so the default surefire include list never selects it. Run it explicitly with
 * {@code ./mvnw -o test -Dtest=OwnBuyPerfMeasurement -Dsurefire.failIfNoSpecifiedTests=false} and optionally
 * {@code -Dperf.recipes=N -Dperf.runs=N -Dperf.threads=N}; the results are printed as {@code PERF} lines.
 *
 * <p>Data are synthetic and seeded (no production data, no account key): raw materials with quotes, layered
 * intermediate and final recipes, partial owned stock and order books around each quote. It measures the domain
 * planning stages the request performs; account loading, SQL and JSON mapping need a database and are not measured here.
 */
public class OwnBuyPerfMeasurement {

    private static final int RAW = 400;
    private static final int RUNS = Integer.getInteger("perf.runs", 5);
    private static final int RECIPES = Integer.getInteger("perf.recipes", 3000);
    private static final int THREADS = Integer.getInteger("perf.threads", 2);

    private final Random rnd = new Random(416);
    private final List<Recipe> recipes = new ArrayList<>();
    private final Map<Integer, PriceQuote> tp = new HashMap<>();
    private final Map<Integer, Integer> owned = new HashMap<>();
    private final List<CharacterCraftingProfile> roster = List.of(
            new CharacterCraftingProfile("A", Map.of("Artificer", 500, "Weaponsmith", 500, "Armorsmith", 500)),
            new CharacterCraftingProfile("B", Map.of("Artificer", 500, "Huntsman", 500, "Tailor", 500)));

    /** Entry point so the class can run from the command line as well as through surefire. */
    @org.junit.jupiter.api.Test
    void measure() throws Exception {
        buildData();
        System.out.println("PERF data: recipes=" + recipes.size() + " items=" + tp.size() + " owned=" + owned.size()
                + " threads=" + THREADS + " runs=" + RUNS);
        CraftingSettings def = new CraftingSettings(true, false, 10_000, false, false, false);
        CraftingSettings both = new CraftingSettings(true, true, 500_000, false, false, false);
        Set<Integer> allowed = new HashSet<>();
        for (Recipe r : recipes) allowed.add(r.recipeId);

        report("default (own, no buy, 1g)", def, allowed);
        report("own + buy (50g)", both, allowed);
        candidateSplit(both, allowed);
    }

    private void report(String label, CraftingSettings s, Set<Integer> allowed) throws Exception {
        CraftingPlanner planner = new CraftingPlanner();
        Map<Integer, CraftResult> results = null;
        long[] plan = new long[RUNS];
        for (int i = -1; i < RUNS; i++) {                   // run -1 is a warm-up
            long t = System.nanoTime();
            results = inPool(() -> planner.evaluateAllCoordinated(recipes, owned, Map.of(), Map.of(), roster, tp, s, allowed));
            if (i >= 0) plan[i] = System.nanoTime() - t;
        }
        Set<Integer> eligible = new HashSet<>();
        for (Map.Entry<Integer, CraftResult> e : results.entrySet()) {
            CraftResult r = e.getValue();
            if (r.craftableCount > 0 && !r.profitUnknown && (r.totalProfitCopper > 0 || r.profitCopper > 0)) eligible.add(e.getKey());
        }
        long[] capture = new long[RUNS];
        long[] depth = new long[RUNS];
        long[] depthPar = new long[RUNS];
        for (int i = -1; i < RUNS; i++) {
            long t = System.nanoTime();
            Map<Integer, CraftingPlanner.AcceptedCrafts> cap = inPool(() -> planner.captureAcceptedCoordinated(
                    recipes, owned, Map.of(), Map.of(), roster, tp, s, allowed, eligible));
            long t2 = System.nanoTime();
            Map<Integer, Recipe> byId = new HashMap<>();
            for (Recipe r : recipes) byId.put(r.recipeId, r);
            final Map<Integer, CraftResult> unit = results;
            // Production baseline: CraftingProfitService.applyDepth walks the eligible rows sequentially.
            inPool(() -> {
                cap.forEach((id, c) -> depthRow(planner, byId.get(id), c, unit.get(id), s, allowed));
                return null;
            });
            long t3 = System.nanoTime();
            // Proposed optimisation (not in production): the same rows in parallel on the pool.
            inPool(() -> {
                cap.entrySet().parallelStream().forEach(e ->
                        depthRow(planner, byId.get(e.getKey()), e.getValue(), unit.get(e.getKey()), s, allowed));
                return null;
            });
            long t4 = System.nanoTime();
            if (i >= 0) { capture[i] = t2 - t; depth[i] = t3 - t2; depthPar[i] = t4 - t3; }
        }
        // STORY-PERF-421 "after": planning that keeps the eligible rows' crafts and plan, then depth without re-simulation.
        long[] planKeep = new long[RUNS];
        long[] depthReuse = new long[RUNS];
        for (int i = -1; i < RUNS; i++) {
            long t = System.nanoTime();
            PlanCapture keep = new PlanCapture(allowed, r -> r.craftableCount > 0 && !r.profitUnknown
                    && (r.totalProfitCopper > 0 || r.profitCopper > 0));
            final Map<Integer, CraftResult> unit2 = inPool(() -> planner.evaluateAllCoordinated(
                    recipes, owned, Map.of(), Map.of(), roster, tp, s, allowed, keep));
            long t2 = System.nanoTime();
            Map<Integer, Recipe> byId = new HashMap<>();
            for (Recipe r : recipes) byId.put(r.recipeId, r);
            inPool(() -> {
                keep.captured().forEach((id, c) -> depthRowReused(planner, byId.get(id), c, unit2.get(id), s, allowed));
                return null;
            });
            long t3 = System.nanoTime();
            if (i >= 0) { planKeep[i] = t2 - t; depthReuse[i] = t3 - t2; }
        }
        System.out.printf("PERF421 [%s] AFTER: planning with capture median %d ms | depth plan+replay reusing plans (sequential) median %d ms | BEFORE: planning %d ms + capture %d ms + depth %d ms%n",
                label, med(planKeep), med(depthReuse), med(plan), med(capture), med(depth));
        System.out.printf("PERF [%s] rows=%d eligibleForDepth=%d | planning median %d ms | depth capture median %d ms | depth plan+replay sequential (production) median %d ms | depth plan+replay parallel (option) median %d ms%n",
                label, results.size(), eligible.size(), med(plan), med(capture), med(depth), med(depthPar));
    }

    private void depthRow(CraftingPlanner planner, Recipe r, CraftingPlanner.AcceptedCrafts c, CraftResult unit,
                          CraftingSettings s, Set<Integer> allowed) {
        Set<Integer> ids = OrderBookDepthPlanner.neededItemIds(r, c.crafts(), s);
        Map<Integer, OrderBook> books = new HashMap<>();
        for (Integer id : ids) books.put(id, book(tp.get(id)));
        DepthPlan p = OrderBookDepthPlanner.plan(r, c.crafts(), c.reusedSeedAfterCraft(), books, tp, s, unit);
        if (p.plannedCount() > 0) {
            planner.evaluateLimitedCoordinated(r, recipes, owned, Map.of(), Map.of(), roster, tp, s, allowed, p.plannedCount());
        }
    }

    private void depthRowReused(CraftingPlanner planner, Recipe r, CraftingPlanner.AcceptedCrafts c, CraftResult unit,
                                CraftingSettings s, Set<Integer> allowed) {
        Set<Integer> ids = OrderBookDepthPlanner.neededItemIds(r, c.crafts(), s);
        Map<Integer, OrderBook> books = new HashMap<>();
        for (Integer id : ids) books.put(id, book(tp.get(id)));
        DepthPlan p = OrderBookDepthPlanner.plan(r, c.crafts(), c.reusedSeedAfterCraft(), books, tp, s, unit);
        if (p.plannedCount() > 0) {
            planner.evaluateLimitedCoordinated(r, recipes, owned, Map.of(), Map.of(), roster, tp, s, allowed, p.plannedCount(), c);
        }
    }

    /** Candidate (a) vs (b) of RecipeSimulator.simulateOnState, timed sequentially per recipe on one thread. */
    private void candidateSplit(CraftingSettings s, Set<Integer> allowed) throws Exception {
        PlannerContext ctx = new PlannerContext(CraftingPlanner.buildRecipesByOutput(recipes), tp, s, allowed, roster);
        Method run = RecipeSimulator.class.getDeclaredMethod("runRoute", Recipe.class, PlannerContext.class,
                PlanState.class, SimulationRoute.class);
        run.setAccessible(true);
        Method wins = RecipeSimulator.class.getDeclaredMethod("ownedFirstWins", Recipe.class, PlannerContext.class,
                RecipeSimulationResult.class, RecipeSimulationResult.class);
        wins.setAccessible(true);
        Method profit = RecipeSimulator.class.getDeclaredMethod("planProfit", Recipe.class, PlannerContext.class,
                RecipeSimulationResult.class);
        profit.setAccessible(true);
        RecipeSimulator sim = new RecipeSimulator();
        long a = 0, b = 0;
        int bWins = 0, sameProfit = 0, sameCrafts = 0, noCraft = 0;
        for (int pass = 0; pass < 2; pass++) {              // pass 0 warms up
            a = 0; b = 0; bWins = 0; sameProfit = 0; sameCrafts = 0; noCraft = 0;
            for (Recipe r : recipes) {
                PlanState base = new PlanState(owned, Map.of(), Map.of());
                base.resetWork(PlanState.MAX_WORK_UNITS);
                PlanState startB = new PlanState(base);
                long t0 = System.nanoTime();
                RecipeSimulationResult ra = (RecipeSimulationResult) run.invoke(sim, r, ctx, base, SimulationRoute.PER_CRAFT);
                long t1 = System.nanoTime();
                RecipeSimulationResult rb = (RecipeSimulationResult) run.invoke(sim, r, ctx, startB, SimulationRoute.OWNED_FIRST);
                long t2 = System.nanoTime();
                a += t1 - t0; b += t2 - t1;
                if (ra.getCraftCount() == 0 && rb.getCraftCount() == 0) noCraft++;
                if (ra.getCraftCount() == rb.getCraftCount()) sameCrafts++;
                try {
                    if ((boolean) wins.invoke(sim, r, ctx, rb, ra)) bWins++;
                    if (ra.getCraftCount() > 0 && ((long) profit.invoke(sim, r, ctx, ra)) == ((long) profit.invoke(sim, r, ctx, rb))) sameProfit++;
                } catch (java.lang.reflect.InvocationTargetException ignored) {
                    // an unrepresentable candidate never wins
                }
            }
        }
        System.out.printf("PERF candidates (sequential, 1 thread): (a) per-craft %d ms | (b) owned-first %d ms | (b) wins %d | identical profit %d | same craft count %d | neither crafts %d of %d%n",
                a / 1_000_000, b / 1_000_000, bWins, sameProfit, sameCrafts, noCraft, recipes.size());
    }

    private static <T> T inPool(Supplier<T> work) throws Exception {
        ForkJoinPool pool = new ForkJoinPool(THREADS);
        try {
            return pool.submit(work::get).get();
        } finally {
            pool.shutdown();
        }
    }

    private static long med(long[] ns) {
        long[] c = ns.clone();
        java.util.Arrays.sort(c);
        return c[c.length / 2] / 1_000_000;
    }

    private static OrderBook book(PriceQuote q) {
        int sell = q.sellUnit == null ? 100 : q.sellUnit;
        int buy = q.buyUnit == null ? 90 : q.buyUnit;
        List<OrderBook.Level> sells = new ArrayList<>();
        List<OrderBook.Level> buys = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            sells.add(new OrderBook.Level(sell + i * Math.max(1, sell / 50), 250L * (i + 1)));
            buys.add(new OrderBook.Level(Math.max(1, buy - i * Math.max(1, buy / 50)), 250L * (i + 1)));
        }
        return new OrderBook(sells, buys);
    }

    private void buildData() {
        for (int i = 1; i <= RAW; i++) {
            int p = 5 + rnd.nextInt(400);
            tp.put(i, new PriceQuote(p, p + 2 + p / 10));
            if (rnd.nextInt(100) < 45) owned.put(i, 20 + rnd.nextInt(600));
        }
        String[] disc = {"Artificer", "Weaponsmith", "Armorsmith", "Huntsman", "Tailor"};
        int inter = RECIPES * 4 / 10;
        int nextRecipe = 1;
        List<Integer> pool = new ArrayList<>();
        for (int i = 1; i <= RAW; i++) pool.add(i);
        for (int n = 0; n < RECIPES; n++) {
            boolean last = n >= inter;
            int out = last ? 100_000 + n : 1000 + n;
            List<Ingredient> ings = new ArrayList<>();
            int cnt = 2 + rnd.nextInt(3);
            Set<Integer> used = new HashSet<>();
            long cost = 0;
            for (int k = 0; k < cnt; k++) {
                int item = pool.get(rnd.nextInt(pool.size()));
                if (!used.add(item)) continue;
                int q = 1 + rnd.nextInt(last ? 6 : 12);
                ings.add(new Ingredient(item, q));
                cost += (long) tp.get(item).buyUnit * q;
            }
            recipes.add(new Recipe(nextRecipe++, out, 1, 0, disc[rnd.nextInt(disc.length)], ings));
            int sellPrice = (int) Math.max(10, cost * (70 + rnd.nextInt(80)) / 100);
            tp.put(out, new PriceQuote(Math.max(1, sellPrice * 9 / 10), sellPrice));
            if (!last) {
                pool.add(out);
                if (rnd.nextInt(100) < 15) owned.put(out, 5 + rnd.nextInt(60));
            }
        }
    }
}
