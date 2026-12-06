package craft;

import org.junit.jupiter.api.Test;
import tradingpost.TradingPostFeePolicy;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static craft.CraftTestFixtures.ingredient;
import static craft.CraftTestFixtures.quote;
import static craft.CraftTestFixtures.recipe;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** The fee the planner deducts is recorded in totalFeeCopper (DOMAIN_SPEC.md 25.2). */
class CraftResultTotalFeeTest {

    @Test
    void fixedOutputRecordsTheFeePerExecution() {
        Recipe root = recipe(1, 100, List.of(ingredient(200, 1)));
        CraftResult result = new CraftingPlanner().evaluateAll(List.of(root), Map.of(), Map.of(200, 3),
                Map.of(100, quote(5, 5), 200, quote(1, 1)), new CraftingSettings(true, false, 0, false, false, false), Set.of(1))
                .get(1);

        assertEquals(3, result.craftableCount);
        assertEquals(15, result.totalSellValueCopper);
        // fee per execution feeOn(5) = 1 (0.75 half up), 3 crafts = 3c, while one fee on 15c would be 2c
        assertEquals(1, TradingPostFeePolicy.feeOn(5));
        assertEquals(2, TradingPostFeePolicy.feeOn(15));
        assertEquals(3, result.totalFeeCopper);
    }
}
