package web;

import craft.CraftResult;
import craft.CraftingPlanner;
import craft.CraftingSettings;
import craft.Ingredient;
import craft.PriceQuote;
import craft.Recipe;
import org.junit.jupiter.api.Test;
import repo.ItemRepository.ItemInfo;
import web.dto.CraftingRowDto;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** outputTradeable on the Profit row (toRow) and the Discovery row (toMarketRow); money values stay unchanged. */
class CraftingRowOutputTradeableTest {

    private static final int OUTPUT = 100;
    private static final int ORE = 200;
    private static final Recipe WIDGET = new Recipe(1, OUTPUT, 1, 0, "Chef", List.of(new Ingredient(ORE, 2)));
    private static final Map<Integer, PriceQuote> TP = Map.of(ORE, new PriceQuote(100, 150));

    private static ItemInfo item(Boolean accountBound) {
        return new ItemInfo(OUTPUT, "Widget", null, 0, null, null, null, null, accountBound);
    }

    private static CraftResult result() {
        CraftingSettings settings = new CraftingSettings(false, true, 0, false, false, true).withMarketValuation();
        return new CraftingPlanner()
                .evaluateAllSingleCraft(List.of(WIDGET), Map.of(), Map.of(), TP, settings, Set.of(1)).get(1);
    }

    @Test
    void accountBoundOutputIsNotTradeableOnProfitAndDiscoveryRows() {
        Map<Integer, ItemInfo> items = Map.of(OUTPUT, item(true));
        assertFalse(CraftingRowMapper.toRow(WIDGET, result(), items, TP).outputTradeable());
        assertFalse(CraftingRowMapper.toMarketRow(WIDGET, result(), items, TP).outputTradeable());
        assertFalse(CraftingRowMapper.toRow(WIDGET, null, items, TP).outputTradeable());
    }

    @Test
    void tradeableOutputWithoutListingsStaysTradeable() {
        Map<Integer, ItemInfo> items = Map.of(OUTPUT, item(false));
        CraftingRowDto profit = CraftingRowMapper.toRow(WIDGET, result(), items, TP);
        CraftingRowDto discovery = CraftingRowMapper.toMarketRow(WIDGET, result(), items, TP);
        assertTrue(profit.outputTradeable());
        assertTrue(discovery.outputTradeable());
        assertEquals(null, profit.outputPrice());
    }

    @Test
    void unknownFlagsOrMissingItemCountAsTradeable() {
        assertTrue(CraftingRowMapper.toRow(WIDGET, result(), Map.of(OUTPUT, item(null)), TP).outputTradeable());
        assertTrue(CraftingRowMapper.toMarketRow(WIDGET, result(), Map.of(), TP).outputTradeable());
    }
}
