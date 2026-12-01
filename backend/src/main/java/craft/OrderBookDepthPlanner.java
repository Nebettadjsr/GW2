package craft;

import tradingpost.TradingPostFeePolicy;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

/**
 * Prices a recipe's accepted crafts at order-book depth and finds the planned count with the highest
 * real total profit (DOMAIN_SPEC.md 20.1, AC-OB-1 to AC-OB-8). No I/O. Only instant buy and instant
 * sell are priced at depth; listing sides, vendor purchases and owned materials keep their value.
 */
public final class OrderBookDepthPlanner {

    private OrderBookDepthPlanner() { }

    /**
     * The items whose order books {@link #plan} reads: the instant-bought, non-vendor items of the accepted crafts
     * (when buying instantly) and the output (when selling instantly).
     */
    public static java.util.Set<Integer> neededItemIds(Recipe recipe, List<ResolvedNeed> acceptedCrafts,
                                                       CraftingSettings settings) {
        java.util.Set<Integer> ids = new java.util.TreeSet<>();
        if (!settings.listingBuy) {
            for (ResolvedNeed craft : acceptedCrafts) {
                Map<Integer, Integer> bought = new HashMap<>();
                craft.accumulateBoughtItems(bought);
                Map<Integer, int[]> vendor = new HashMap<>();
                craft.accumulateVendorPurchases(vendor);
                for (Map.Entry<Integer, Integer> e : bought.entrySet()) {
                    int[] v = vendor.get(e.getKey());
                    if (e.getValue() - (v == null ? 0 : v[0]) > 0) ids.add(e.getKey());
                }
            }
        }
        if (!settings.listingSell) ids.add(recipe.outputItemId);
        return ids;
    }

    /**
     * @param acceptedCrafts the accepted crafts of a capturing simulation, in craft order
     * @param reusedSeedAfterCraft the root's cumulative between-craft seed reuse after each accepted craft
     *                             ({@link RecipeSimulationResult#getReusedSeedAfterEachCraft()}); may be empty
     * @param books          order books by item id (instant-bought items and the output)
     * @param tp             unit quotes, used for listing-buy / listing-sell sides
     * @param unitResult     the unit-quote result of the same simulation (Research Note estimate)
     */
    public static DepthPlan plan(Recipe recipe, List<ResolvedNeed> acceptedCrafts, List<Integer> reusedSeedAfterCraft,
                                 Map<Integer, OrderBook> books,
                                 Map<Integer, PriceQuote> tp, CraftingSettings settings, CraftResult unitResult) {
        int n = acceptedCrafts.size();
        boolean instantBuy = !settings.listingBuy;
        boolean instantSell = !settings.listingSell;
        ResearchNoteEstimate noteEstimate = unitResult == null ? null : unitResult.noteEstimate;
        Integer listingSellUnit = null;
        PriceQuote outQuote = tp.get(recipe.outputItemId);
        if (!instantSell && outQuote != null) listingSellUnit = outQuote.sellUnit;

        // Cumulative state after k crafts, index k.
        Map<Integer, Long> boughtUnits = new HashMap<>();
        long nonDepthCash = 0;
        long opportunity = 0;
        long noteUnits = 0;

        long[] profit = new long[n + 1];
        long[] cash = new long[n + 1];
        long[] gross = new long[n + 1];
        boolean[] eligible = new boolean[n + 1];
        boolean[] overBudget = new boolean[n + 1];
        boolean[] marketOk = new boolean[n + 1];
        Integer[] limiting = new Integer[n + 1];

        for (int k = 1; k <= n; k++) {
            ResolvedNeed craft = acceptedCrafts.get(k - 1);
            Map<Integer, Integer> bought = new HashMap<>();
            craft.accumulateBoughtItems(bought);
            Map<Integer, int[]> vendor = new HashMap<>();
            craft.accumulateVendorPurchases(vendor);
            long craftCash = craft.getBuyCostCopper();
            if (instantBuy) {
                for (Map.Entry<Integer, Integer> e : bought.entrySet()) {
                    int[] v = vendor.get(e.getKey());
                    long tpUnits = e.getValue() - (v == null ? 0 : v[0]);
                    if (tpUnits <= 0) continue;
                    boughtUnits.merge(e.getKey(), tpUnits, Math::addExact);
                    PriceQuote q = tp.get(e.getKey());
                    if (q != null && q.sellUnit != null) {
                        craftCash = Math.subtractExact(craftCash, Math.multiplyExact(tpUnits, (long) q.sellUnit));
                    }
                }
            }
            nonDepthCash = Math.addExact(nonDepthCash, craftCash);
            opportunity = Math.addExact(opportunity, craft.getOpportunityCostCopper());
            noteUnits = Math.addExact(noteUnits, craft.getWalletNoteUnits());
            long reusedSeed = k <= reusedSeedAfterCraft.size() ? reusedSeedAfterCraft.get(k - 1) : 0;

            long depthCost = 0;
            boolean ok = true;
            for (Map.Entry<Integer, Long> e : boughtUnits.entrySet()) {
                OrderBook book = books.get(e.getKey());
                OptionalLong c = book == null ? OptionalLong.empty() : book.buyCost(e.getValue());
                if (c.isEmpty()) {
                    ok = false;
                    if (limiting[k] == null || e.getKey() < limiting[k]) limiting[k] = e.getKey();
                } else {
                    depthCost = Math.addExact(depthCost, c.getAsLong());
                }
            }
            long units = outputUnits(recipe, k, reusedSeed);
            long sellGross = 0;
            if (instantSell) {
                if (units > 0) {
                    OrderBook book = books.get(recipe.outputItemId);
                    OptionalLong p = book == null ? OptionalLong.empty() : book.sellProceeds(units);
                    if (p.isEmpty()) {
                        ok = false;
                        if (limiting[k] == null) limiting[k] = recipe.outputItemId;
                    } else {
                        sellGross = p.getAsLong();
                    }
                }
            } else if (listingSellUnit != null) {
                sellGross = Math.multiplyExact(units, (long) listingSellUnit);
            }
            long cashCost = Math.addExact(depthCost, nonDepthCash);
            boolean budget = settings.maxBuyCopper > 0 && cashCost > settings.maxBuyCopper;
            long notes = noteEstimate != null && noteUnits > 0 ? noteEstimate.costCopperExact(noteUnits) : 0;
            long fee = sellGross > 0 ? TradingPostFeePolicy.feeOn(sellGross) : 0;
            eligible[k] = ok && !budget;
            overBudget[k] = budget;
            marketOk[k] = ok;
            cash[k] = cashCost;
            gross[k] = sellGross;
            profit[k] = sellGross - fee - cashCost - opportunity - notes;
            if (ok) limiting[k] = null;
        }

        // AC-OB-5: highest real total among eligible k and k = 0; smallest k on a tie.
        int best = 0;
        for (int k = 1; k <= n; k++) {
            if (eligible[k] && profit[k] > profit[best]) best = k;
        }
        if (best == n) {
            return result(best, n, cash, gross, profit, DepthPlan.StopReason.PLAN, 0, null);
        }
        int next = best + 1;
        if (!marketOk[next]) {
            return result(best, n, cash, gross, profit, DepthPlan.StopReason.MARKET, 0, limiting[next]);
        }
        if (overBudget[next]) {
            return result(best, n, cash, gross, profit, DepthPlan.StopReason.BUDGET, 0, null);
        }
        if (profit[next] < profit[best]) {
            if (best == 0) return lossRow(n, eligible, cash, gross, profit);
            return result(best, n, cash, gross, profit, DepthPlan.StopReason.LOSS, next, null);
        }
        if (best == 0) return lossRow(n, eligible, cash, gross, profit);
        return result(best, n, cash, gross, profit, DepthPlan.StopReason.NO_GAIN, 0, null);
    }

    /** Nothing is profitable but some count is eligible: the largest eligible count with its real totals. */
    private static DepthPlan lossRow(int n, boolean[] eligible, long[] cash, long[] gross, long[] profit) {
        int largest = 0;
        for (int k = 1; k <= n; k++) if (eligible[k]) largest = k;
        boolean breakEven = profit[1] == 0;
        return result(largest, n, cash, gross, profit, breakEven ? DepthPlan.StopReason.NO_GAIN : DepthPlan.StopReason.LOSS,
                breakEven ? 0 : 1, null);
    }

    private static DepthPlan result(int count, int n, long[] cash, long[] gross, long[] profit,
                                    DepthPlan.StopReason reason, int lossPoint, Integer item) {
        return new DepthPlan(count, n, cash[count], gross[count], profit[count], reason, lossPoint, item);
    }

    /** Whole output units of {@code k} crafts: outputs, or the expected units rounded down (less reused seed). */
    private static long outputUnits(Recipe recipe, int k, long reusedSeed) {
        if (recipe.hasExpectedYield()) {
            BigDecimal units = recipe.expectedYield.mean().multiply(BigDecimal.valueOf(k))
                    .subtract(BigDecimal.valueOf(reusedSeed));
            return Math.max(0, units.setScale(0, RoundingMode.FLOOR).longValueExact());
        }
        return Math.multiplyExact((long) recipe.outputCount, k);
    }
}
