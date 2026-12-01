package craft;

/**
 * The planned craft count of a recipe priced at order-book depth (DOMAIN_SPEC.md 20.1, AC-OB-5 to
 * AC-OB-8). Totals are exact copper; {@code totalBuyCost} is the cash purchase cost (the budget basis).
 *
 * @param lossPoint     the craft number whose cost lowers the real total, for {@link StopReason#LOSS}; else 0
 * @param limitingItemId the item whose book limits the count, for {@link StopReason#MARKET}; else null
 */
public record DepthPlan(int plannedCount, int possibleCount, long totalBuyCost, long totalSellValue,
                        long totalProfit, StopReason stopReason, int lossPoint, Integer limitingItemId) {

    public enum StopReason { LOSS, MARKET, BUDGET, NO_GAIN, PLAN }
}
