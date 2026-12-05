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
import static org.junit.jupiter.api.Assertions.assertNull;

/** Discovery's market-based row (DOMAIN_SPEC.md 2.2.2): one price mode, no inventory, "—" (null) when unknown. */
class CraftingRowMapperMarketRowTest {

    private static final int OUTPUT = 100;
    private static final int ORE = 200;
    private static final int PLANK = 300;
    private static final int LOG = 400;
    private static final int MYSTERY = 500;

    private static final Recipe WIDGET = new Recipe(1, OUTPUT, 1, 0, "Chef", List.of(new Ingredient(ORE, 2)));
    private static final Recipe PLANK_WIDGET = new Recipe(2, OUTPUT, 1, 0, "Chef", List.of(new Ingredient(PLANK, 1)));
    private static final Recipe PLANK_RECIPE = new Recipe(3, PLANK, 1, 0, "Chef", List.of(new Ingredient(LOG, 3)));
    private static final Recipe UNKNOWN_WIDGET = new Recipe(4, OUTPUT, 1, 0, "Chef", List.of(new Ingredient(MYSTERY, 1)));

    /** Quote arguments are (highest buy order, lowest sell listing). */
    private static final Map<Integer, PriceQuote> TP = Map.of(
            OUTPUT, new PriceQuote(1_000, 1_200),
            ORE, new PriceQuote(100, 150),
            LOG, new PriceQuote(40, 50));

    private static CraftingRowDto row(Recipe recipe, boolean listing, Map<Integer, PriceQuote> tp,
                                      Map<Integer, Integer> inventory) {
        CraftingSettings settings = new CraftingSettings(false, true, 0, listing, listing, true).withMarketValuation();
        List<Recipe> all = List.of(WIDGET, PLANK_WIDGET, PLANK_RECIPE, UNKNOWN_WIDGET);
        CraftResult result = new CraftingPlanner()
                .evaluateAllSingleCraft(all, inventory, Map.of(), tp, settings, Set.of(1, 2, 3, 4))
                .get(recipe.recipeId);
        return CraftingRowMapper.toMarketRow(recipe, result, Map.of(), tp);
    }

    @Test
    void worstCaseBuysAtTheInstantBuyPriceAndSellsAtTheInstantSellPrice() {
        CraftingRowDto row = row(WIDGET, false, TP, Map.of());

        assertEquals(300, row.buyCostCopper());                  // 2 x 150 (lowest sell listing)
        assertEquals(1_000, row.totalSellValueCopper());         // highest buy order; the profit deducts the 15 % fee
        assertEquals(550, row.totalProfitCopper());
        assertEquals(183, row.roiPercent());
    }

    @Test
    void bestCaseBuysAtTheBuyOrderPriceAndSellsAtTheListingPrice() {
        CraftingRowDto row = row(WIDGET, true, TP, Map.of());

        assertEquals(200, row.buyCostCopper());                  // 2 x 100 (highest buy order)
        assertEquals(1_200, row.totalSellValueCopper());         // lowest listing; the profit deducts the 15 % fee
        assertEquals(820, row.totalProfitCopper());
        assertEquals(410, row.roiPercent());
    }

    @Test
    void ownedMaterialsNeverChangeMaterialsOrProfit() {
        CraftingRowDto without = row(WIDGET, false, TP, Map.of());
        CraftingRowDto with = row(WIDGET, false, TP, Map.of(ORE, 50));

        assertEquals(without, with);
    }

    @Test
    void anUntradeableIngredientCountsAtItsCraftingCostInTheSameMode() {
        CraftingRowDto instant = row(PLANK_WIDGET, false, TP, Map.of());
        CraftingRowDto listing = row(PLANK_WIDGET, true, TP, Map.of());

        assertEquals(150, instant.buyCostCopper());              // 3 logs at the instant-buy 50
        assertEquals(850 - 150, instant.totalProfitCopper());
        assertEquals(120, listing.buyCostCopper());              // 3 logs at the buy order 40
    }

    @Test
    void anIngredientWithoutAnyPriceOrRecipeLeavesMaterialsAndProfitUnknown() {
        CraftingRowDto row = row(UNKNOWN_WIDGET, false, TP, Map.of());

        assertNull(row.buyCostCopper());
        assertNull(row.totalProfitCopper());
        assertNull(row.roiPercent());
        assertEquals(1_000, row.totalSellValueCopper());         // the output quote alone decides Sell value
    }

    @Test
    void anOutputWithoutATradingPostPriceHasNoSellValueAndNoProfitNeverZero() {
        Map<Integer, PriceQuote> noOutputPrice = Map.of(ORE, new PriceQuote(100, 150));
        CraftingRowDto row = row(WIDGET, false, noOutputPrice, Map.of());

        assertEquals(300, row.buyCostCopper());
        assertNull(row.totalSellValueCopper());
        assertNull(row.totalProfitCopper());
        assertNull(row.roiPercent());
    }

    @Test
    void roiRoundsTiesHalfUpAwayFromZero() {
        assertEquals(1, CraftingRowMapper.roiPercent(1, 200));
        assertEquals(-1, CraftingRowMapper.roiPercent(-1, 200));
        assertEquals(-2, CraftingRowMapper.roiPercent(-3, 200));
        assertEquals(2, CraftingRowMapper.roiPercent(3, 200));
        assertEquals(0, CraftingRowMapper.roiPercent(0, 200));
    }
}
