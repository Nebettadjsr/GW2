package web.dto;

import java.util.List;

/**
 * One visible recipe and its coordinated calculation result, as reported by the crafting
 * calculation routes (STORY-API-001 Profit, STORY-API-002 Discovery).
 *
 * <p>Shared because both routes project the same pair of domain objects - a {@code craft.Recipe}
 * and the {@code craft.CraftResult} the planner produced for it - so a caller reads a row the same
 * way on either route. It carries the authoritative values the domain produced; nothing here is
 * recomputed or re-derived.
 *
 * <p>When the calculation produced no result for this recipe, {@code resultAvailable} is false and
 * every result-derived field is null; the recipe itself is still reported rather than omitted.
 *
 * <p>Presentation-level text (status labels, "no TP" markers, missing-material summaries,
 * search blobs) is deliberately absent: it is a rendering rule, not domain state. The per-row
 * resolution tree is likewise not part of this contract; Profit and Discovery serve it through
 * their selected-row resolution routes.
 *
 * <p>This type exists only at the HTTP boundary: it is not a domain, persistence or GW2 API model.
 *
 * @param craftableCount      completed crafts the domain determined were possible
 * @param buyCostCopper       total buy cost for {@code craftableCount} crafts
 * @param matsSellValueCopper material sell value per single craft
 * @param totalMatsSellValueCopper authoritative total opportunity value of owned materials consumed
 * @param revenueCopper       gross revenue per single craft, with no selling fee deducted
 *                            (DOMAIN_SPEC.md 24/25)
 * @param profitCopper        profit per single craft, after DOMAIN_SPEC.md 25's 15% Trading Post fee
 *                            on that gross revenue. Copied from {@code craft.CraftResult}; no fee is
 *                            applied, re-applied or reversed at this boundary
 * @param totalSellValueCopper the domain's authoritative total sell value for {@code craftableCount}
 *                            crafts (DOMAIN_SPEC.md 2.1.1): the applicable Trading Post sell value of
 *                            everything those crafts produce, with the recipe's output quantity
 *                            already in it and no selling fee deducted (DOMAIN_SPEC.md 25). Copied
 *                            from {@code craft.CraftResult}; never recomputed here from revenue and
 *                            count, so a value that disagrees with that product is still reported as
 *                            the domain stated it
 * @param averageSellUnitCopper {@code totalSellValueCopper} divided by the output items sold for the counted
 *                            crafts ({@code craftableCount} times {@code outputCount}; a Mystic Forge row
 *                            divides by its expected sellable units), rounded half up to the copper, in the same
 *                            price mode as the total. Null when the total is null or 0 or no item is counted;
 *                            null on Discovery market-table rows
 * @param totalProfitCopper   the domain's authoritative total profit, on the same after-fee basis as
 *                            {@code profitCopper} (DOMAIN_SPEC.md 27), never recomputed here
 * @param totalProfitBeforeFeeCopper {@code totalProfitCopper} plus the Trading Post fee the
 *                            planner deducted for it (per execution for fixed outputs, once on the total for expected
 *                            yields and order-book depth rows; DOMAIN_SPEC.md 25.2), so before-fee minus that fee is
 *                            {@code totalProfitCopper}; null whenever {@code totalProfitCopper} is null.
 *                            Null on Discovery market-table rows
 * @param roiPercent          profit divided by materials in whole percent; null when materials are 0 or the
 *                            profit or materials are unknown
 * @param totalMaterialsCopper the true input value of all {@code craftableCount} crafts: owned materials at the
 *                            value the profit already charges for them, plus bought materials at their buy cost
 *                            (DOMAIN_SPEC.md 25); null when unknown. Discovery: the materials of one attempt
 * @param outputTradeable   false when the output item is account bound or soulbound on acquire and so cannot be
 *                            sold on the Trading Post (its sell value is unknown, not 0); true otherwise, also for a
 *                            tradeable item without current listings and when the flags are not fetched yet
 * @param blockedReason       {@code craft.BlockedReason} name; {@code NONE} when not blocked
 * @param outputPrice         the raw trading-post quote for the output item, null when unquoted
 * @param missingToBuy        still-missing materials for {@code craftableCount} crafts
 * @param missingToBuyOne     still-missing materials for one further craft
 * @param iconUrl             this application's image URL for the recipe's <em>output item</em>
 *                            (see {@code domain.icons.ItemIconUrls}) - a recipe has no icon of its own - or
 *                            null when that item's retained metadata is absent or not an accepted
 *                            source. Display metadata only: it never affects craftability, a result's
 *                            availability or any economic value
 * @param unvaluedOwnedInput true when an owned sellable input had no Trading Post value, crafting
 *                            cost or vendor value (DOMAIN_SPEC.md 11.2); its cost was taken as 0 only
 *                            because it could not be valued, so the profit is not a confident figure
 * @param expectedYield     null for ordinary rows; otherwise the Forge source and, for estimated rows, the expected
 *                            yield/range/profit hint computed by the backend (frontend renders, never recomputes)
 * @param currencyCosts       null for item-only recipes. Otherwise the exact per-craft/total currency spending,
 *                            the wallet state and the conditional-gold-margin facts; currency is never valued
 *                            as zero and {@code profitCopper} is then explicitly before these costs
 * @param includesStockSale true exactly when Expert mode is on and the row's selected plan sells owned materials
 *                            (the plan whose detail returns a non-empty {@code sellFromStock}); false otherwise,
 *                            always on Discovery rows
 */
public record CraftingRowDto(int recipeId,
                             int outputItemId,
                             String outputName,
                             int outputCount,
                             String disciplines,
                             int minRating,
                             boolean resultAvailable,
                             Integer craftableCount,
                             Integer buyCostCopper,
                             Integer matsSellValueCopper,
                             Integer totalMatsSellValueCopper,
                             Integer revenueCopper,
                             Integer profitCopper,
                             Integer totalSellValueCopper,
                             Integer averageSellUnitCopper,
                             Integer totalProfitCopper,
                             Integer totalProfitBeforeFeeCopper,
                             String blockedReason,
                             TradingPostQuoteDto outputPrice,
                             List<MissingItemDto> missingToBuy,
                             List<MissingItemDto> missingToBuyOne,
                             List<String> ingredientNames,
                             String iconUrl,
                             boolean unvaluedOwnedInput,
                             CurrencyCostsDto currencyCosts,
                             ExpectedYieldDto expectedYield,
                             OrderBookDto orderBook,
                             Integer roiPercent,
                             Integer totalMaterialsCopper,
                             boolean outputTradeable,
                             boolean includesStockSale) {
}
