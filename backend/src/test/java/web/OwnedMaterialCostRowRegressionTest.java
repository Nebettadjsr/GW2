package web;

import craft.CraftResult;
import craft.CraftingPlanner;
import craft.CraftingSettings;
import craft.Ingredient;
import craft.PriceQuote;
import craft.Recipe;
import org.junit.jupiter.api.Test;
import web.dto.CraftingRowDto;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * STORY-FIX-001 regression: owned sellable materials carry their Trading Post opportunity cost
 * (DOMAIN_SPEC.md sections 11 and 25-27), owned bound materials do not (section 11.1), and the row
 * the API reports carries exactly the figures the domain computed.
 *
 * <p>Every expected copper amount below is calculated by hand from the quotes in the test, not read
 * back from the code under test. Fee: 15% of gross revenue (section 25).
 */
class OwnedMaterialCostRowRegressionTest {

    private static final int OUTPUT = 100;
    private static final int MATERIAL = 200;

    // Output sells instantly for 1000c gross -> 150c fee. Material: instant-sell 40c, instant-buy 50c.
    private static final Map<Integer, PriceQuote> TP = Map.of(
            OUTPUT, new PriceQuote(1000, 1200),
            MATERIAL, new PriceQuote(40, 50));

    private static final List<Recipe> RECIPES = List.of(
            new Recipe(1, OUTPUT, 1, 0, "Artificer", List.of(new Ingredient(MATERIAL, 3))));

    /** Own materials, buying allowed up to 50c in total (enough for exactly one purchased unit). */
    private static final CraftingSettings SETTINGS = new CraftingSettings(true, true, 50, false, false, false);

    private static CraftingRowDto row(Map<Integer, Integer> sellable, Map<Integer, Integer> bound,
                                      CraftingSettings settings) throws Exception {
        CraftResult result = new CraftingPlanner()
                .evaluateAll(RECIPES, sellable, bound, TP, settings, Set.of(1)).get(1);
        return CraftingRowMapper.toRow(RECIPES.get(0), result, Map.of(), TP);
    }

    @Test
    void fullyOwnedSellableMaterialsCostTheirTradingPostValueNotZero() throws Exception {
        CraftingRowDto row = row(Map.of(MATERIAL, 3), Map.of(), SETTINGS);

        // One craft: 3 owned x 40c = 120c, 102c after the 15% fee; nothing purchased.
        assertEquals(1, row.craftableCount());
        assertEquals(0, row.buyCostCopper());
        assertEquals(102, row.matsSellValueCopper());
        assertEquals(102, row.totalMatsSellValueCopper());
        assertEquals(1000, row.revenueCopper());
        // 1000 - 150 fee - 0 bought - 102 owned after fee
        assertEquals(748, row.profitCopper());
        assertEquals(748, row.totalProfitCopper());
    }

    @Test
    void mixedOwnedAndPurchasedMaterialsChargeBothCosts() throws Exception {
        CraftingRowDto row = row(Map.of(MATERIAL, 2), Map.of(), SETTINGS);

        // 2 owned x 40c = 80c, 68c after the 15% fee, 1 bought x 50c = 50c cash; the next craft would need
        // 150c more and exceeds the 50c budget, so exactly one craft.
        assertEquals(1, row.craftableCount());
        assertEquals(50, row.buyCostCopper());
        assertEquals(68, row.matsSellValueCopper());
        assertEquals(68, row.totalMatsSellValueCopper());
        // 1000 - 150 - 50 - 68
        assertEquals(732, row.profitCopper());
        assertEquals(732, row.totalProfitCopper());
    }

    @Test
    void boundOwnedMaterialsCarryNoOpportunityCost() throws Exception {
        CraftingRowDto row = row(Map.of(), Map.of(MATERIAL, 3), SETTINGS);

        // Accepted bound-input behaviour (section 11.1): usable, never sold, so no opportunity cost.
        assertEquals(1, row.craftableCount());
        assertEquals(0, row.buyCostCopper());
        assertEquals(0, row.matsSellValueCopper());
        // 1000 - 150
        assertEquals(850, row.profitCopper());
        assertEquals(850, row.totalProfitCopper());
    }

    @Test
    void boundIsConsumedFirstAndOnlyTheSellableRemainderIsCosted() throws Exception {
        CraftingRowDto row = row(Map.of(MATERIAL, 1), Map.of(MATERIAL, 2), SETTINGS);

        // 2 bound (free) + 1 sellable x 40c.
        assertEquals(1, row.craftableCount());
        assertEquals(34, row.matsSellValueCopper());
        // 1000 - 150 - 34 (40c after the 15% fee)
        assertEquals(816, row.profitCopper());
    }

    @Test
    void multipleCraftsTotalTheOpportunityCostOfEveryCraft() throws Exception {
        CraftingSettings noBuying = new CraftingSettings(true, false, 0, false, false, false);
        CraftingRowDto row = row(Map.of(MATERIAL, 6), Map.of(), noBuying);

        // Two crafts, each 3 x 40c = 120c, 102c after the 15% fee; per-craft profit 748, total 2 x 748.
        assertEquals(2, row.craftableCount());
        assertEquals(102, row.matsSellValueCopper());
        assertEquals(204, row.totalMatsSellValueCopper());
        assertEquals(748, row.profitCopper());
        assertEquals(1496, row.totalProfitCopper());
        assertEquals(2000, row.totalSellValueCopper());
    }

    // ---- DOMAIN_SPEC.md 11.2: a sellable owned item with no usable Trading Post side -------------

    private static final int OUTPUT2 = 300;
    private static final int RAW = 400;
    private static final int REFINED = 500;

    /** Instant-sell side missing (null) for the owned item, as for an item with only buy orders. */
    private static final Map<Integer, PriceQuote> NO_SELL_SIDE_TP = Map.of(
            OUTPUT2, new PriceQuote(1000, 1200),
            REFINED, new PriceQuote(null, null),
            RAW, new PriceQuote(10, 20));

    private static final CraftingSettings OWN_ONLY = new CraftingSettings(true, false, 0, false, false, false);

    private static CraftResult resultWith(Map<Integer, PriceQuote> tp, List<Recipe> recipes,
                                          Map<Integer, Integer> vendorValues,
                                          Map<Integer, Integer> sellable) {
        return new CraftingPlanner().withVendorValues(vendorValues)
                .evaluateAll(recipes, sellable, Map.of(), tp, OWN_ONLY, Set.of(2)).get(2);
    }

    private static final List<Recipe> NEEDS_REFINED = List.of(
            new Recipe(2, OUTPUT2, 1, 0, "Artificer", List.of(new Ingredient(REFINED, 2))),
            // Refined is crafted from 3 raw (buy side 20c each) per 1 refined: crafting cost 60c.
            new Recipe(3, REFINED, 1, 0, "Artificer", List.of(new Ingredient(RAW, 3))));

    @Test
    void ownedItemWithoutTpQuoteIsValuedByItsCraftingCostNotZero() {
        CraftResult r = resultWith(NO_SELL_SIDE_TP, NEEDS_REFINED, Map.of(), Map.of(REFINED, 2));

        // 2 refined x (3 raw x 20c) = 120c opportunity cost. 1000 - 150 fee - 120.
        assertEquals(1, r.craftableCount);
        assertEquals(120, r.matsSellValueCopper);
        assertEquals(730, r.profitCopper);
        assertFalse(r.unvaluedOwnedInput);
    }

    @Test
    void ownedItemWithoutTpQuoteOrRecipeFallsBackToVendorValue() {
        List<Recipe> noRefinedRecipe = List.of(NEEDS_REFINED.get(0));
        CraftResult r = resultWith(NO_SELL_SIDE_TP, noRefinedRecipe, Map.of(REFINED, 25), Map.of(REFINED, 2));

        // 2 x 25c vendor value = 50c. 1000 - 150 - 50.
        assertEquals(50, r.matsSellValueCopper);
        assertEquals(800, r.profitCopper);
        assertFalse(r.unvaluedOwnedInput);
    }

    @Test
    void ownedItemWithNoValueAtAllIsFlaggedUnvaluedNotSilentlyFree() {
        List<Recipe> noRefinedRecipe = List.of(NEEDS_REFINED.get(0));
        CraftResult r = resultWith(NO_SELL_SIDE_TP, noRefinedRecipe, Map.of(), Map.of(REFINED, 2));

        assertEquals(0, r.matsSellValueCopper);
        assertTrue(r.unvaluedOwnedInput);
        assertTrue(CraftingRowMapper.toRow(noRefinedRecipe.get(0), r, Map.of(), NO_SELL_SIDE_TP)
                .unvaluedOwnedInput());
    }

    @Test
    void tradeableOwnedItemWithUsableQuoteIsNotFlagged() throws Exception {
        assertFalse(row(Map.of(MATERIAL, 3), Map.of(), SETTINGS).unvaluedOwnedInput());
    }

    @Test
    void recursiveValuationUsesCheaperCraftingRouteForQuotedIntermediate() {
        List<Recipe> recipes = List.of(NEEDS_REFINED.get(0), NEEDS_REFINED.get(1),
                new Recipe(4, RAW, 1, 0, "Artificer", List.of(new Ingredient(600, 1))));
        Map<Integer, PriceQuote> quotes = new java.util.HashMap<>(NO_SELL_SIDE_TP);
        quotes.put(600, new PriceQuote(1, 2));
        CraftResult result = resultWith(quotes, recipes, Map.of(), Map.of(REFINED, 2));

        // Six raw are needed. Crafting each from a 2c ingredient beats buying raw at 20c.
        assertEquals(12, result.matsSellValueCopper);
        assertEquals(838, result.profitCopper);
        var explanation = new craft.SingleCraftExplainer().explainIndividual(recipes.get(0),
                recipes, Map.of(REFINED, 2), Map.of(), quotes, OWN_ONLY, Set.of(2));
        assertEquals(12, explanation.root().effectiveCostCopper());
    }

    @Test
    void vendorSellValueIsNotAnAcquisitionPriceForQuotedIngredients() {
        CraftResult result = resultWith(NO_SELL_SIDE_TP, NEEDS_REFINED,
                Map.of(RAW, 1), Map.of(REFINED, 2));
        // Raw costs 20c to obtain. Its 1c vendor SELL value is not a purchasing offer.
        assertEquals(120, result.matsSellValueCopper);
    }

    @Test
    void cyclicValuationTerminatesAndUsesVendorFallback() {
        List<Recipe> recipes = List.of(NEEDS_REFINED.get(0),
                new Recipe(3, REFINED, 1, 0, "Artificer", List.of(new Ingredient(RAW, 1))),
                new Recipe(4, RAW, 1, 0, "Artificer", List.of(new Ingredient(REFINED, 1))));
        CraftResult result = resultWith(Map.of(OUTPUT2, new PriceQuote(1000, 1200)),
                recipes, Map.of(REFINED, 25), Map.of(REFINED, 2));
        assertEquals(50, result.matsSellValueCopper);
        assertFalse(result.unvaluedOwnedInput);
    }

    @Test
    void batchValueIsRoundedAfterMultiplyingConsumedQuantity() {
        List<Recipe> recipes = List.of(
                new Recipe(2, OUTPUT2, 1, 0, "Artificer", List.of(new Ingredient(REFINED, 5))),
                new Recipe(3, REFINED, 5, 0, "Artificer", List.of(new Ingredient(RAW, 2))));
        CraftResult result = resultWith(Map.of(OUTPUT2, new PriceQuote(1000, 1200),
                RAW, new PriceQuote(1, 1)), recipes, Map.of(), Map.of(REFINED, 5));
        // Five owned units replace a batch costing 2c, not five independently rounded 1c units.
        assertEquals(2, result.matsSellValueCopper);
        assertEquals(848, result.profitCopper);
    }

    @Test
    void fractionalValueSurvivesMultipleRecipeLevels() {
        List<Recipe> recipes = List.of(
                new Recipe(2, OUTPUT2, 1, 0, "Artificer", List.of(new Ingredient(REFINED, 15))),
                new Recipe(3, REFINED, 3, 0, "Artificer", List.of(new Ingredient(RAW, 1))),
                new Recipe(4, RAW, 5, 0, "Artificer", List.of(new Ingredient(600, 2))));
        CraftResult result = resultWith(Map.of(OUTPUT2, new PriceQuote(1000, 1200),
                600, new PriceQuote(1, 1)), recipes, Map.of(), Map.of(REFINED, 15));
        assertEquals(2, result.matsSellValueCopper);
        assertFalse(result.unvaluedOwnedInput);
    }

    @Test
    void separateAcceptedCraftsShareTheConsumedBatchValue() {
        List<Recipe> recipes = List.of(
                new Recipe(2, OUTPUT2, 1, 0, "Artificer", List.of(new Ingredient(REFINED, 1))),
                new Recipe(3, REFINED, 5, 0, "Artificer", List.of(new Ingredient(RAW, 2))));
        CraftResult result = resultWith(Map.of(OUTPUT2, new PriceQuote(1000, 1200),
                RAW, new PriceQuote(1, 1)), recipes, Map.of(), Map.of(REFINED, 5));
        assertEquals(5, result.craftableCount);
        assertEquals(2, result.totalMatsSellValueCopper);
        assertEquals(4248, result.totalProfitCopper);
    }

    @Test
    void materialsAreTheOwnedValuePlusTheBoughtCostAndTheProfitIsSellValueLessFeeAndMaterials() throws Exception {
        CraftingRowDto row = row(Map.of(MATERIAL, 2), Map.of(), SETTINGS);

        // Hand-calculated: 2 owned x 40c = 80c, 68c after the 15% fee; 1 unit bought at 50c.
        assertEquals(1, row.craftableCount());
        assertEquals(68, row.totalMatsSellValueCopper());
        assertEquals(50, row.buyCostCopper());
        assertEquals(118, row.totalMaterialsCopper());
        // 1000 sell value - 150 fee - 118 materials; ROI = 732 / 118 = 620.3 -> 620 %.
        assertEquals(1000, row.totalSellValueCopper());
        assertEquals(732, row.totalProfitCopper());
        assertEquals(620, row.roiPercent());
    }

    @Test
    void roiIsUnknownWhenNoCraftNeedsAnyMaterial() throws Exception {
        CraftingRowDto row = row(Map.of(), Map.of(), new CraftingSettings(true, false, 0, false, false, false));

        // Nothing is craftable, so there are no materials to divide by: unknown, never 0 or infinite.
        assertEquals(0, row.craftableCount());
        assertEquals(0, row.totalMaterialsCopper());
        assertEquals(null, row.roiPercent());
    }
}
