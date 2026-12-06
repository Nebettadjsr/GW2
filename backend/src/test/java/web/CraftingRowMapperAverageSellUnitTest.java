package web;

import craft.CraftResult;
import craft.DepthPlan;
import craft.Ingredient;
import craft.Recipe;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** averageSellUnitCopper: total sell value per output item sold, rounded half up; null when not established. */
class CraftingRowMapperAverageSellUnitTest {

    private static Recipe recipe(int outputCount) {
        return new Recipe(1, 101, outputCount, 100, "Artificer", List.of(new Ingredient(201, 1)));
    }

    private static CraftResult unit() {
        return new CraftResult(101, "Artificer", 100, Map.of(), Map.of(), 1000, 0, 100, 75, 7500, 10000, null,
                craft.BlockedReason.NONE);
    }

    private static CraftResult atDepth(int planned, int totalSell) {
        DepthPlan plan = new DepthPlan(planned, 100, 40, totalSell, 300, DepthPlan.StopReason.LOSS, 5, null);
        return CraftResult.atDepth(unit(), plan, Set.of(101, 201));
    }

    @Test
    void twoLevelBookTotalIsDividedByItemsAndRounded() {
        // 2 items at 400 plus 1 item at 601 walk two levels: 1001 / 3 = 333.67
        assertEquals(334, CraftingRowMapper.toRow(recipe(1), atDepth(3, 1001), Map.of(), Map.of()).averageSellUnitCopper());
    }

    @Test
    void halfRoundsUp() {
        assertEquals(3, CraftingRowMapper.toRow(recipe(1), atDepth(2, 5), Map.of(), Map.of()).averageSellUnitCopper());
    }

    @Test
    void outputCountDividesByItemsNotCrafts() {
        // 3 crafts x 2 items = 6 items; 1001 / 6 = 166.83
        assertEquals(167, CraftingRowMapper.toRow(recipe(2), atDepth(3, 1001), Map.of(), Map.of()).averageSellUnitCopper());
    }

    @Test
    void nullWhenTheTotalIsZeroOrThereIsNoCountedCraft() {
        assertNull(CraftingRowMapper.toRow(recipe(1), atDepth(3, 0), Map.of(), Map.of()).averageSellUnitCopper());
        assertNull(CraftingRowMapper.toRow(recipe(1), atDepth(0, 400), Map.of(), Map.of()).averageSellUnitCopper());
        assertNull(CraftingRowMapper.toRow(recipe(1), null, Map.of(), Map.of()).averageSellUnitCopper());
    }
}
