package web.dto;

/**
 * The order-book outcome of one Crafting Profit row (DOMAIN_SPEC.md 20.1). {@code state} is {@code APPLIED},
 * {@code LOADING}, {@code UNAVAILABLE} or {@code NOT_NEEDED}; the remaining fields are present only when
 * {@code APPLIED}: the row's craft count is then {@code plannedCount}, {@code possibleCount} is what the
 * ordinary calculation could craft, and the three totals are the depth values for the planned count
 * (unit quotes and per-craft values stay at the unit quotes).
 *
 * @param stopReason {@code PLAN}, {@code MARKET}, {@code BUDGET}, {@code LOSS} or {@code NO_GAIN} (AC-OB-8)
 * @param lossPoint  the craft number whose cost lowers the real total, for {@code LOSS}; else 0
 * @param limitingItemId the item whose order book limits the count, for {@code MARKET}; else null
 * @param booksVersion a digest of the versions of exactly the books this row needed (empty when none); the page
 *                 sends it back with the detail request so a changed book of the selected row is noticed
 */
public record OrderBookDto(String state,
                           Integer plannedCount,
                           Integer possibleCount,
                           Long totalBuyCostCopper,
                           Long totalSellValueCopper,
                           Long totalProfitCopper,
                           String stopReason,
                           Integer lossPoint,
                           Integer limitingItemId,
                           String booksVersion) {

    public static final OrderBookDto NOT_NEEDED = new OrderBookDto("NOT_NEEDED", null, null, null, null, null,
            null, null, null, "");
}
