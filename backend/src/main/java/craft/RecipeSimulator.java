package craft;

import tradingpost.TradingPostFeePolicy;

import java.util.Map;

public class RecipeSimulator {

    /** UD-003 / DOMAIN_SPEC.md section 28: accepted maximum across all simulation phases. */
    static final int MAX_CRAFTS = 250;

    private final CraftingResolver resolver;

    /**
     * Optional accepted-craft limit used by resolution explanations. Table calculations keep the
     * existing 250-craft behavior; explanation runs can stop at the selected result's counted craft
     * quantity without attempting an additional craft.
     */
    private final int acceptedCraftLimit;
    private final boolean captureAcceptedCrafts;
    /** True for a replay of an already selected result: the full plan's candidate is run without comparing again. */
    private final boolean replaySelectedRoute;
    /** A replay's selected plan known from the planning pass (null: select it again). */
    private SimulationRoute knownRoute;
    private boolean knownWorkLimited;
    private PlanCapture candidateCounts;

    public RecipeSimulator() {
        this(new CraftingResolver(), 0, false);
    }

    RecipeSimulator(CraftingResolver resolver, boolean stopAfterFirstCraft) {
        this(resolver, stopAfterFirstCraft ? 1 : 0, stopAfterFirstCraft);
    }

    RecipeSimulator(CraftingResolver resolver, int acceptedCraftLimit, boolean captureAcceptedCrafts) {
        this(resolver, acceptedCraftLimit, captureAcceptedCrafts, false);
    }

    /** A simulator replaying a selected result limited to {@code acceptedCraftLimit} crafts on its selected route. */
    static RecipeSimulator replay(CraftingResolver resolver, int acceptedCraftLimit) {
        return new RecipeSimulator(resolver, acceptedCraftLimit, true, true);
    }

    /** As {@link #replay(CraftingResolver, int)} for a plan already selected by the full pass (no second selection). */
    static RecipeSimulator replay(CraftingResolver resolver, int acceptedCraftLimit, SimulationRoute route,
                                  boolean selectionWorkLimited) {
        RecipeSimulator sim = replay(resolver, acceptedCraftLimit);
        sim.knownRoute = route;
        sim.knownWorkLimited = selectionWorkLimited;
        return sim;
    }

    RecipeSimulator withCandidateCounts(PlanCapture counts) {
        this.candidateCounts = counts;
        return this;
    }

    private RecipeSimulator(CraftingResolver resolver, int acceptedCraftLimit, boolean captureAcceptedCrafts,
                            boolean replaySelectedRoute) {
        this.replaySelectedRoute = replaySelectedRoute;
        this.resolver = resolver;
        this.acceptedCraftLimit = acceptedCraftLimit;
        this.captureAcceptedCrafts = captureAcceptedCrafts;
    }

    public RecipeSimulationResult simulateRecipe(
            Recipe recipe,
            PlannerContext ctx,
            PlanState baseState
                                                ) {
        return simulateOnState(recipe, ctx, PlanState.journalledCopy(baseState));
    }

    /** Caller owns this state exclusively and restores it after the recipe, including on failure. */
    RecipeSimulationResult simulateOnState(Recipe recipe, PlannerContext ctx, PlanState state) {
        boolean both = ctx.settings.useOwnMats && ctx.settings.allowBuying;
        if (!both) {
            return timedRoute(recipe, ctx, state, SimulationRoute.PER_CRAFT);
        }
        if (!ctx.settings.expertMode && !(replaySelectedRoute && acceptedCraftLimit > 0)) {
            // DOMAIN_SPEC.md section 22: by default only plan (b), owned stock first, is planned.
            return timedRoute(recipe, ctx, state, SimulationRoute.OWNED_FIRST);
        }
        if (replaySelectedRoute && acceptedCraftLimit > 0 && knownRoute != null) {
            RecipeSimulationResult replayed = runRoute(recipe, ctx, state, knownRoute);
            if (knownWorkLimited) replayed.setBlockedReason(BlockedReason.WORK_LIMIT);
            return replayed;
        }
        if (replaySelectedRoute && acceptedCraftLimit > 0) {
            // A replay of a selected result (explanation, depth replay) runs the candidate the full plan selected;
            // it never compares again on its own, shorter horizon. The full plan gets a fresh budget identical to
            // the row's, so the selection matches the row and the replay's own budget is untouched.
            PlanState fullPlanStart = new PlanState(state);
            fullPlanStart.resetWork(state.workLimit());
            RecipeSimulationResult selected = new RecipeSimulator(resolver, 0, false)
                    .simulateOnState(recipe, ctx, fullPlanStart);
            RecipeSimulationResult replayed = runRoute(recipe, ctx, state, selected.getRoute());
            // The selection's exploration was incomplete (DOMAIN_SPEC.md section 30): the replayed prefix keeps that.
            if (selected.getBlockedReason() == BlockedReason.WORK_LIMIT) {
                replayed.setBlockedReason(BlockedReason.WORK_LIMIT);
            }
            return replayed;
        }
        // Plan (a) runs on the live state, its net effect is captured and rolled back so plan (b) starts from the
        // identical state without a full copy. The work counter is shared and never journalled (as it was with a copy).
        // A state that drops committed journal entries (not reusable) cannot roll back past an accepted craft: it
        // keeps the copy.
        boolean journalled = state.isReusable();
        PlanState ownedFirstStart = journalled ? state : new PlanState(state);
        int mark = state.mark();

        // DOMAIN_SPEC.md section 22 plan (a): each craft takes the route with the lowest effective cost.
        int workBeforeA = state.workUsed();
        RecipeSimulationResult result = timedRoute(recipe, ctx, state, SimulationRoute.PER_CRAFT);
        int workA = state.workUsed() - workBeforeA;
        PlanState.Delta effectA = null;
        if (journalled) {
            effectA = state.captureDelta(mark);
            state.rollbackTo(mark);
        }
        // Plan (b): owned materials first (a no-buy pass, then the requested policy). The plan with the higher
        // total profit for its reported count wins; a tie keeps (a).
        CandidateBSkip skipMode = candidateCounts == null ? CandidateBSkip.OFF : candidateCounts.skipMode();
        boolean skippable = skipMode != CandidateBSkip.OFF && ownedFirstCannotWin(recipe, ctx, ownedFirstStart, workA);
        if (skippable && skipMode == CandidateBSkip.ON) {
            candidateCounts.skipDecided(false);
            if (journalled) state.applyDelta(effectA);
            return result;
        }
        RecipeSimulationResult ownedFirst = timedRoute(recipe, ctx, ownedFirstStart, SimulationRoute.OWNED_FIRST);
        RecipeSimulationResult selected = result;
        try {
            if (ownedFirstWins(recipe, ctx, ownedFirst, result)) selected = ownedFirst;
        } catch (ArithmeticException outOfRange) {
            // an unrepresentable candidate never displaces the per-craft plan
        }
        if (journalled && selected == result) {
            state.rollbackTo(mark);
            state.applyDelta(effectA);
        }
        if (candidateCounts != null) {
            candidateCounts.candidatesCompared(selected == ownedFirst);
            countCandidateAGain(recipe, ctx, selected, result, ownedFirst);
        }
        // The work counter is shared by both candidates: a refusal in either leaves the root's exploration
        // incomplete (DOMAIN_SPEC.md section 30), whichever candidate won. The accepted prefix is kept.
        boolean statusChanged = state.isWorkExhausted() && selected.getBlockedReason() != BlockedReason.WORK_LIMIT;
        if (statusChanged) {
            selected.setBlockedReason(BlockedReason.WORK_LIMIT);
        }
        // A violation is any visible difference between skipping (b) and the full path: the chosen candidate
        // or the limitation status.
        if (skippable) candidateCounts.skipDecided(selected == ownedFirst || statusChanged);
        return selected;
    }

    /**
     * True when candidate (b) provably cannot beat (a) for {@code recipe} (DOMAIN_SPEC.md section 22), judged on the
     * state both candidates start from and conservative: any doubt returns false.
     *
     * <p>(b) first runs a no-buy pass, then the requested policy. If nothing the tree can touch is owned, that first
     * pass finds no ingredient to use, accepts no craft and (rolled back) leaves the state unchanged, so the second
     * pass is exactly plan (a); a tie keeps (a). "Nothing" means: no item of the recipe's whole tree (every recipe
     * that can produce an ingredient, transitively, and the output itself) has stock in any pool or surplus, no
     * recipe in it needs a currency, is a vendor acquisition or has no ingredient (those can craft without stock).
     * (b)'s extra work must also be unable to change a work-limited outcome (section 30): the budget is shared, so the
     * skip needs {@code used + bound + workA <= limit}, where {@code workA} is what (a) just spent (the second pass of
     * (b) repeats it exactly) and {@code bound} is {@link #noBuyPassWorkBound} for the omitted no-buy pass.
     */
    private static boolean ownedFirstCannotWin(Recipe recipe, PlannerContext ctx, PlanState start, int workA) {
        if (start.isWorkExhausted()) return false;
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        java.util.ArrayDeque<Recipe> todo = new java.util.ArrayDeque<>();
        if (hasOwned(recipe.outputItemId, start)) return false;
        todo.push(recipe);
        seen.add(recipe.outputItemId);
        while (!todo.isEmpty()) {
            Recipe r = todo.pop();
            if (r.isVendor() || r.isMysticForge() || r.ingredients.isEmpty()
                    || (r.currencies != null && !r.currencies.isEmpty())) {
                return false;
            }
            for (Ingredient ing : r.ingredients) {
                if (hasOwned(ing.itemId, start)) return false;
                if (!seen.add(ing.itemId)) continue;
                for (Recipe producer : ctx.recipesByOutput.getOrDefault(ing.itemId, java.util.List.of())) {
                    todo.push(producer);
                }
            }
        }
        long room = (long) start.workLimit() - start.workUsed() - workA;
        return room >= 0 && noBuyPassWorkBound(recipe, ctx, room) <= room;
    }

    private static final int BOUND_MAX_DEPTH = 64;

    /**
     * Upper bound on the work units (crafting attempts) the omitted no-buy pass could charge, computed from the tree
     * alone, without surplus reuse, early exits or memoisation, so it only over-counts. Every attempt of a recipe
     * charges one unit and expands each ingredient; an ingredient resolves each producing recipe (a seed promotion
     * resolves an item twice) and a coordinated roster tries each recipe once per character. An ingredient that is
     * already being crafted on the path charges one blocked attempt per producer. Returns {@code cap + 1} as soon as
     * the bound exceeds {@code cap} (or the tree is deeper than {@link #BOUND_MAX_DEPTH}).
     */
    private static long noBuyPassWorkBound(Recipe root, PlannerContext ctx, long cap) {
        long perAttempt = ctx.isCoordinated() ? 2L * (ctx.coordinatedRoster.size() + 1) : 2L;
        long[] total = {0};
        boolean ok = boundVisit(root, ctx.isCoordinated() ? ctx.coordinatedRoster.size() + 1 : 1, perAttempt, ctx, cap,
                new java.util.HashSet<>(), total, 0);
        return ok ? total[0] : cap + 1;
    }

    private static boolean boundVisit(Recipe r, long times, long perAttempt, PlannerContext ctx, long cap,
                                      java.util.Set<Integer> path, long[] total, int depth) {
        total[0] += times;
        if (total[0] > cap || times > cap || depth > BOUND_MAX_DEPTH) return false;
        path.add(r.outputItemId);
        try {
            for (Ingredient ing : r.ingredients) {
                java.util.List<Recipe> producers = ctx.recipesByOutput.getOrDefault(ing.itemId, java.util.List.of());
                long childTimes = Math.multiplyHigh(times, perAttempt) == 0 ? times * perAttempt : cap + 1;
                if (path.contains(ing.itemId)) {
                    total[0] += childTimes * producers.size();
                    if (total[0] > cap) return false;
                    continue;
                }
                for (Recipe producer : producers) {
                    if (!boundVisit(producer, childTimes, perAttempt, ctx, cap, path, total, depth + 1)) return false;
                }
            }
            return true;
        } finally {
            path.remove(r.outputItemId);
        }
    }

    private static boolean hasOwned(int itemId, PlanState s) {
        return s.hasOwned(itemId);
    }

    /** Measures what candidate (a) adds over (b) (copper) and where the selection shows fewer crafts; changes nothing. */
    private void countCandidateAGain(Recipe recipe, PlannerContext ctx, RecipeSimulationResult selected,
                                     RecipeSimulationResult perCraft, RecipeSimulationResult ownedFirst) {
        if (selected.getCraftCount() < ownedFirst.getCraftCount()) candidateCounts.selectedHasFewerCraftsThanB();
        if (selected != perCraft) return;
        try {
            long gain = planProfit(recipe, ctx, perCraft) - planProfit(recipe, ctx, ownedFirst);
            if (gain > 0) candidateCounts.candidateAWon(recipe.recipeId, gain);
        } catch (ArithmeticException outOfRange) {
            // a profit that is not computable is not counted
        }
    }

    /**
     * A candidate without accepted crafts never displaces one with crafts, whatever the reason (work limit, budget,
     * missing price): a loss row keeps showing what can be made. Then the plan with more crafts wins, so owned stock
     * never shows fewer crafts than it allows. With equal crafts the higher total profit wins; a tie keeps the
     * per-craft plan.
     */
    private static boolean ownedFirstWins(Recipe recipe, PlannerContext ctx, RecipeSimulationResult ownedFirst,
                                          RecipeSimulationResult perCraft) {
        boolean ownedHas = ownedFirst.getCraftCount() > 0;
        boolean perCraftHas = perCraft.getCraftCount() > 0;
        if (ownedHas != perCraftHas) return ownedHas;
        // DOMAIN_SPEC.md section 22 (owner rule): owned stock never shows fewer crafts than it allows.
        if (ownedFirst.getCraftCount() > perCraft.getCraftCount()) return true;
        // DOMAIN_SPEC.md section 2.1.0: an unpriced-currency plan never wins against a fully valued one.
        if (ownedFirst.spendsUnpricedCurrency() != perCraft.spendsUnpricedCurrency()) {
            return !ownedFirst.spendsUnpricedCurrency();
        }
        return planProfit(recipe, ctx, ownedFirst) > planProfit(recipe, ctx, perCraft);
    }

    /** {@link #runRoute} of a planning candidate, counted and timed (two nanoTime calls) when a capture is attached. */
    private RecipeSimulationResult timedRoute(Recipe recipe, PlannerContext ctx, PlanState state,
                                               SimulationRoute route) {
        if (candidateCounts == null) return runRoute(recipe, ctx, state, route);
        long t0 = System.nanoTime();
        try {
            return runRoute(recipe, ctx, state, route);
        } finally {
            candidateCounts.simulated(route == SimulationRoute.OWNED_FIRST, System.nanoTime() - t0);
        }
    }

    private RecipeSimulationResult runRoute(Recipe recipe, PlannerContext ctx, PlanState state,
                                            SimulationRoute route) {
        RecipeSimulationResult result = new RecipeSimulationResult(recipe.recipeId, recipe.outputItemId);
        result.setRoute(route);
        if (route == SimulationRoute.OWNED_FIRST) {
            simulatePhase(recipe, ctx.withBuyingDisabled(), state, result);
        }
        simulatePhase(recipe, ctx, state, result);
        result.setCurrencyTotal(state.currencySpentSnapshot());
        return result;
    }

    /** The plan total the planner reports for {@code sim}: sell value less fee, purchases, opportunity cost and Notes. */
    private static long planProfit(Recipe recipe, PlannerContext ctx, RecipeSimulationResult sim) {
        int crafts = sim.getCraftCount();
        if (crafts == 0) return 0;
        long sellTotal;
        long feeTotal;
        if (recipe.hasExpectedYield()) {
            sellTotal = expectedSellTotal(recipe, ctx, crafts, sim.getReusedSeedUnits());
            feeTotal = sellTotal > 0 ? TradingPostFeePolicy.feeOn(sellTotal) : 0;
        } else {
            int revenueOne = CostEvaluator.computeRevenue(recipe, ctx.tp, ctx.settings);
            sellTotal = (long) revenueOne * crafts;
            feeTotal = revenueOne > 0 ? TradingPostFeePolicy.feeOn(revenueOne) * crafts : 0;
        }
        long notes = 0;
        ResearchNoteEstimate estimate = ctx.researchNoteEstimate();
        if (sim.getWalletNoteUnitsTotal() > 0 && estimate.available()) {
            notes = estimate.costCopper(sim.getWalletNoteUnitsTotal());
        }
        return sellTotal - feeTotal - sim.getBuyCostTotal() - sim.getOpportunityCostTotal() - notes;
    }

    private void simulatePhase(
            Recipe recipe,
            PlannerContext ctx,
            PlanState state,
            RecipeSimulationResult result
                              ) {
        while (true) {
            if (result.getCraftCount() >= MAX_CRAFTS) {
                break;
            }
            if (acceptedCraftLimit > 0 && result.getCraftCount() >= acceptedCraftLimit) {
                break;
            }

            // Each additional batch is attempted on the live state and undone if it turns out to
            // be unaffordable or unsatisfiable; the accepted batches stay. Previously every one of
            // these up-to-250 iterations copied the entire state before attempting
            // (STORY-PERF-001).
            int mark = state.mark();
            int surplusBefore = state.surplusOf(recipe.outputItemId);
            Map<Integer, Integer> spentBefore = state.currencySpentSnapshot();

            ResolveResult rr = resolver.resolveOneCraft(recipe, ctx, state);
            ResolvedNeed root = rr.getRoot();

            // The ordinary economic route can exceed the cash budget. Retry once minimizing cash at each
            // choice, retaining a mix of affordable purchases and crafts rather than switching every ingredient.
            if (budgetExceeded(ctx, result, rr) && root.getQtySatisfied() >= root.getQtyRequested()
                    && !ctx.minimizeBuyCost) {
                state.rollbackTo(mark);
                if (candidateCounts != null) candidateCounts.budgetRetried();
                ResolveResult retry = resolver.resolveOneCraft(recipe, ctx.withBuyCostMinimized(), state);
                if (retry.getRoot().getQtySatisfied() >= retry.getRoot().getQtyRequested()
                        && !budgetExceeded(ctx, result, retry)) {
                    rr = retry;
                    root = rr.getRoot();
                } else {
                    state.rollbackTo(mark);
                    rr = resolver.resolveOneCraft(recipe, ctx, state);
                    root = rr.getRoot();
                }
            }

            if (root.getQtySatisfied() < root.getQtyRequested()) {
                state.rollbackTo(mark);
                result.setBlockedReason(root.getBlockedReason());
                result.setBlockedAttempt(root);
                break;
            }

            int nextBuyTotal;
            try {
                // Every accumulated total, and each batch's effective cost, must stay representable.
                nextBuyTotal = Math.addExact(result.getBuyCostTotal(), rr.getBuyCostCopper());
                int nextOpportunityTotal = Math.addExact(result.getOpportunityCostTotal(),
                        rr.getOpportunityCostCopper());
                Math.addExact(nextBuyTotal, nextOpportunityTotal);
                rr.getEffectiveCostCopper();
            } catch (ArithmeticException outOfRange) {
                state.rollbackTo(mark);
                result.setBlockedReason(BlockedReason.VALUE_RANGE);
                result.setBlockedAttempt(root);
                break;
            }

            long noteCostTotal;
            try {
                // The estimated wallet-Note value is part of the cumulative profit: rounded up once over the
                // cumulative Note quantity, so a craft that would push it out of range is rejected alone.
                long cumulativeNotes = Math.addExact(result.getWalletNoteUnitsTotal(), (long) root.getWalletNoteUnits());
                ResearchNoteEstimate noteEstimate = ctx.researchNoteEstimate();
                noteCostTotal = cumulativeNotes > 0 && noteEstimate.available()
                        ? noteEstimate.costCopper(cumulativeNotes) : 0;
            } catch (ArithmeticException outOfRange) {
                state.rollbackTo(mark);
                result.setBlockedReason(BlockedReason.VALUE_RANGE);
                result.setBlockedAttempt(root);
                break;
            }

            int prospectiveReused = result.getReusedSeedUnits();
            if (recipe.hasExpectedYield() && recipe.selfSeedUnits() > 0) {
                int consumedNow = Math.max(0, surplusBefore - state.surplusOf(recipe.outputItemId));
                prospectiveReused += Math.min(consumedNow, result.seedCreditOutstanding());
            }
            if (!aggregatesRepresentable(recipe, ctx, result.getCraftCount() + 1, prospectiveReused,
                    nextBuyTotal, Math.addExact(result.getOpportunityCostTotal(), rr.getOpportunityCostCopper())
                            + noteCostTotal)) {
                // Keep the batches already accepted; only this one would push a revenue/profit
                // aggregate outside the supported range.
                state.rollbackTo(mark);
                result.setBlockedReason(BlockedReason.VALUE_RANGE);
                result.setBlockedAttempt(root);
                break;
            }

            if (ctx.settings.maxBuyCopper > 0 && nextBuyTotal > ctx.settings.maxBuyCopper) {
                state.rollbackTo(mark);
                result.setBlockedReason(BlockedReason.INSUFFICIENT_BUDGET);
                result.setBlockedAttempt(root);
                break;
            }

            result.setBlockedReason(BlockedReason.NONE);
            result.setBlockedAttempt(null);
            // Accepted: this batch is never revisited, so its undo information can be dropped -
            // without this the journal would grow across all 250 iterations.
            state.commitTo(mark);

            // A promotion consuming its own output as a seed: units an earlier batch's guaranteed minimum left in
            // surplus and this batch consumed are reused exactly once (never sold and consumed). Only the guaranteed
            // minimum is credited for the next batch; fractional expected surplus is never guaranteed inventory.
            if (recipe.hasExpectedYield() && recipe.selfSeedUnits() > 0) {
                int consumed = Math.max(0, surplusBefore - state.surplusOf(recipe.outputItemId));
                int reused = Math.min(consumed, result.seedCreditOutstanding());
                result.addReusedSeedUnits(reused);
                int credit = result.seedCreditOutstanding() - reused + recipe.expectedYield.min();
                result.setSeedCreditOutstanding(credit);
                state.addSurplus(recipe.outputItemId, recipe.expectedYield.min());
            }

            if (result.getCraftCount() == 0) {
                result.setFirstCraft(root);
                result.setCurrencyFirstCraft(difference(state.currencySpentSnapshot(), spentBefore));
            }

            if (root.usesExpectedYield()) result.markUsesExpectedYield();
            if (captureAcceptedCrafts) result.addAcceptedCraft(root);

            result.setLastCraft(root);
            result.incrementCraftCount();
            result.addBuyCost(rr.getBuyCostCopper());
            result.addOpportunityCost(rr.getOpportunityCostCopper());
            if (rr.hasUnvaluedOwnedInput()) result.markUnvaluedOwnedInput();
            if (root.spendsUnpricedCurrency()) {
                result.markUnpricedCurrency();
                result.markUnpricedCurrencies(root.unpricedCurrencyIds());
            }
            result.addWalletNoteUnits(root.getWalletNoteUnits());

            result.accumulatePurchasesOf(root);

            if (result.getCraftCount() >= MAX_CRAFTS) {
                break;
            }
        }
    }

    private static boolean budgetExceeded(PlannerContext ctx, RecipeSimulationResult result, ResolveResult rr) {
        return ctx.settings.maxBuyCopper > 0
                && (long) result.getBuyCostTotal() + rr.getBuyCostCopper() > ctx.settings.maxBuyCopper;
    }

    /**
     * Whether the revenue and profit totals for {@code crafts} batches stay inside the int range
     * the result reports, evaluated exactly in long arithmetic. Reject an unrepresentable per-craft
     * revenue here too, so standalone explanations and planner rows report the same VALUE_RANGE.
     */
    private static boolean aggregatesRepresentable(Recipe recipe, PlannerContext ctx, int crafts, int reusedSeed,
                                                   long buyTotal, long opportunityTotal) {
        int revenueOne;
        try {
            revenueOne = CostEvaluator.computeRevenue(recipe, ctx.tp, ctx.settings);
        } catch (ArithmeticException outOfRange) {
            return false;
        }
        long sellTotal;
        long feeTotal;
        if (recipe.hasExpectedYield()) {
            // The exact aggregate the planner reports: one floor over (crafts x mean - reused seed), one fee.
            try {
                sellTotal = expectedSellTotal(recipe, ctx, crafts, reusedSeed);
            } catch (ArithmeticException outOfRange) {
                return false;
            }
            feeTotal = fits(sellTotal) && sellTotal > 0 ? TradingPostFeePolicy.feeOn(sellTotal) : 0;
        } else {
            long feeOne = revenueOne > 0 ? TradingPostFeePolicy.feeOn(revenueOne) : 0;
            sellTotal = (long) revenueOne * crafts;
            feeTotal = feeOne * crafts;
        }
        long profit = sellTotal - feeTotal - buyTotal - opportunityTotal;
        return fits(sellTotal) && fits(profit);
    }

    /** Exact gross expected sell value (copper) for {@code crafts} batches less reused seed units; floored once. */
    static long expectedSellTotal(Recipe recipe, PlannerContext ctx, int crafts, int reusedSeed) {
        Integer unit = CostEvaluator.outputUnit(recipe, ctx.tp, ctx.settings);
        if (unit == null) return 0;
        java.math.BigDecimal units = recipe.expectedYield.mean().multiply(java.math.BigDecimal.valueOf(crafts))
                .subtract(java.math.BigDecimal.valueOf(reusedSeed));
        return ExpectedYield.floorCopper(units, unit);
    }

    private static Map<Integer, Integer> difference(Map<Integer, Integer> after, Map<Integer, Integer> before) {
        if (after.isEmpty()) return Map.of();
        Map<Integer, Integer> delta = new java.util.TreeMap<>();
        after.forEach((id, spent) -> {
            int d = spent - before.getOrDefault(id, 0);
            if (d > 0) delta.put(id, d);
        });
        return Map.copyOf(delta);
    }

    private static boolean fits(long value) {
        return value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE;
    }

}
