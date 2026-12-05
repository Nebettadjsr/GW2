package web;

import craft.BlockedReason;
import craft.CraftResult;
import craft.PriceQuote;
import craft.Recipe;
import org.junit.jupiter.api.Test;
import repo.ItemRepository;
import web.dto.CraftingRowDto;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** DOMAIN_SPEC.md 25: totalProfitCopper = totalProfitBeforeFeeCopper - fee. */
class CraftingRowMapperProfitBeforeFeeTest {

    private static final Recipe RECIPE = new Recipe(1, 100, 1, 0, "Chef", List.of());
    private static final Map<Integer, ItemRepository.ItemInfo> ITEMS = Map.of();
    private static final Map<Integer, PriceQuote> TP = Map.of();

    private static CraftResult result(boolean profitUnknown) {
        // sell 63226, materials 32260: before fee 30966, fee 9484, after fee 21482
        CraftResult r = new CraftResult(100, "Chef", 1, Map.of(), Map.of(), 0, 0, 63_226, 21_482, 21_482,
                63_226, null, BlockedReason.NONE, 32_260, Map.of());
        r.profitUnknown = profitUnknown;
        return r;
    }

    @Test
    void profitBeforeFeeIsSellValueMinusMaterialsAndProfitStaysAfterFee() {
        CraftingRowDto row = CraftingRowMapper.toRow(RECIPE, result(false), ITEMS, TP);

        assertEquals(30_966, row.totalProfitBeforeFeeCopper());
        assertEquals(21_482, row.totalProfitCopper());
    }

    @Test
    void profitBeforeFeeIsNullWhenTheProfitIsUnknown() {
        assertNull(CraftingRowMapper.toRow(RECIPE, result(true), ITEMS, TP).totalProfitBeforeFeeCopper());
    }

    @Test
    void profitBeforeFeeIsNullWithoutAResult() {
        assertNull(CraftingRowMapper.toRow(RECIPE, null, ITEMS, TP).totalProfitBeforeFeeCopper());
    }

    @Test
    void marketRowsCarryNoProfitBeforeFee() {
        assertNull(CraftingRowMapper.toMarketRow(RECIPE, result(false), ITEMS, TP).totalProfitBeforeFeeCopper());
    }
}
