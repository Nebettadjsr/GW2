package web;

import craft.BlockedReason;
import craft.CraftResult;
import craft.DepthPlan;
import craft.PriceQuote;
import craft.Recipe;
import org.junit.jupiter.api.Test;
import repo.ItemRepository;
import web.dto.CraftingRowDto;

import java.util.List;
import java.util.Map;
import java.util.Set;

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
        // The fee the planner deducted; the fixture carries it explicitly because before-fee is profit + this fee.
        r.totalFeeCopper = 9_484;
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
    void depthRowAddsTheSingleFeeOnTheDepthGross() {
        // The unit result's per-execution fee must not survive: depth charges feeOn(1001) = 150 once.
        CraftResult unit = result(false);
        unit.totalFeeCopper = 7;
        DepthPlan plan = new DepthPlan(3, 100, 40, 1001, 300, DepthPlan.StopReason.LOSS, 5, null);
        CraftResult depth = CraftResult.atDepth(unit, plan, Set.of(101, 201));

        assertEquals(150, depth.totalFeeCopper);
        assertEquals(300 + 150, CraftingRowMapper.toRow(RECIPE, depth, ITEMS, TP).totalProfitBeforeFeeCopper());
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
