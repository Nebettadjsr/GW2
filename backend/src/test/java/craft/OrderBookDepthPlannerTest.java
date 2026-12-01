package craft;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class OrderBookDepthPlannerTest {

    private static final int OUT = 100;
    private static final int MAT = 1;
    private static final CraftingSettings INSTANT = new CraftingSettings(true, true, 0, false, false, true);
    private static final CraftingSettings LISTING = new CraftingSettings(true, true, 0, true, true, true);

    private static OrderBook.Level lv(int price, long cum) { return new OrderBook.Level(price, cum); }

    private static OrderBook sells(OrderBook.Level... l) { return new OrderBook(List.of(l), List.of()); }

    private static OrderBook buys(OrderBook.Level... l) { return new OrderBook(List.of(), List.of(l)); }

    private static Recipe recipe() {
        return CraftTestFixtures.recipe(1, OUT, List.of(CraftTestFixtures.ingredient(MAT, 1)));
    }

    /** A craft that bought {@code units} of MAT at the unit quote {@code cost}. */
    private static ResolvedNeed craft(int units, int cost, int opportunity) {
        ResolvedNeed root = new ResolvedNeed(OUT, 1);
        root.setBuyCostCopper(cost);
        root.setOpportunityCostCopper(opportunity);
        if (units > 0) {
            ResolvedNeed child = new ResolvedNeed(MAT, units);
            child.setQtyBought(units);
            child.setBuyCostCopper(cost);
            root.addChild(child);
        }
        return root;
    }

    private static List<ResolvedNeed> crafts(int n) {
        List<ResolvedNeed> list = new ArrayList<>();
        for (int i = 0; i < n; i++) list.add(craft(1, 10, 0));
        return list;
    }

    private static final Map<Integer, PriceQuote> TP = Map.of(
            MAT, CraftTestFixtures.quote(8, 10), OUT, CraftTestFixtures.quote(50, 100));

    private static CraftResult unit() {
        return new CraftResult(OUT, "", 0, Map.of(), Map.of(), 0, 0, 0, 0, 0, null);
    }

    private static DepthPlan plan(Recipe r, List<ResolvedNeed> c, Map<Integer, OrderBook> books,
                                  CraftingSettings s) {
        return OrderBookDepthPlanner.plan(r, c, List.of(), books, TP, s, unit());
    }

    @Test
    void depthPriceAcrossLevelsAndMarketCannotCover() {
        OrderBook book = new OrderBook(List.of(lv(10, 2), lv(60, 5)), List.of(lv(50, 1), lv(40, 4)));
        assertEquals(0, book.buyCost(0).getAsLong());
        assertEquals(10 + 10 + 60, book.buyCost(3).getAsLong());
        assertEquals(20 + 180, book.buyCost(5).getAsLong());
        assertFalse(book.buyCost(6).isPresent());
        assertEquals(50 + 40 * 2, book.sellProceeds(3).getAsLong());
        assertFalse(book.sellProceeds(5).isPresent());
    }

    @Test
    void lossPointAfterKCrafts() {
        // Net per craft 50 - fee; cost 10, 10, then 60 each: k=2 is the peak, craft 3 loses.
        Map<Integer, OrderBook> books = Map.of(MAT, sells(lv(10, 2), lv(60, 100)), OUT, buys(lv(50, 100)));
        DepthPlan p = plan(recipe(), crafts(6), books, INSTANT);
        assertEquals(2, p.plannedCount());
        assertEquals(6, p.possibleCount());
        assertEquals(DepthPlan.StopReason.LOSS, p.stopReason());
        assertEquals(3, p.lossPoint());
        assertEquals(100, p.totalSellValue());
        assertEquals(20, p.totalBuyCost());
        assertEquals(100 - 15 - 20, p.totalProfit());
    }

    @Test
    void marketCapRecordsLimitingItem() {
        Map<Integer, OrderBook> books = Map.of(MAT, sells(lv(10, 2), lv(60, 3)), OUT, buys(lv(200, 100)));
        DepthPlan p = plan(recipe(), crafts(6), books, INSTANT);
        assertEquals(3, p.plannedCount());
        assertEquals(DepthPlan.StopReason.MARKET, p.stopReason());
        assertEquals(MAT, p.limitingItemId());
    }

    @Test
    void marketCapOnOutputBook() {
        Map<Integer, OrderBook> books = Map.of(MAT, sells(lv(10, 100)), OUT, buys(lv(200, 2)));
        DepthPlan p = plan(recipe(), crafts(4), books, INSTANT);
        assertEquals(2, p.plannedCount());
        assertEquals(DepthPlan.StopReason.MARKET, p.stopReason());
        assertEquals(OUT, p.limitingItemId());
    }

    @Test
    void budgetReachedAtDepthButWithinBudgetAtUnitQuotes() {
        CraftingSettings budget = new CraftingSettings(true, true, 100, false, false, true);
        Map<Integer, OrderBook> books = Map.of(MAT, sells(lv(10, 2), lv(60, 100)), OUT, buys(lv(200, 100)));
        // Six crafts cost 60 at the unit quote (within 100) but 200 at depth.
        DepthPlan p = plan(recipe(), crafts(6), books, budget);
        assertEquals(3, p.plannedCount());
        assertEquals(DepthPlan.StopReason.BUDGET, p.stopReason());
        assertEquals(80, p.totalBuyCost());
        assertNull(p.limitingItemId());
    }

    @Test
    void firstCraftLosingReportsLargestEligibleCountWithNegativeTotals() {
        Map<Integer, OrderBook> books = Map.of(MAT, sells(lv(500, 100)), OUT, buys(lv(50, 100)));
        DepthPlan p = plan(recipe(), crafts(3), books, INSTANT);
        assertEquals(3, p.plannedCount());
        assertEquals(DepthPlan.StopReason.LOSS, p.stopReason());
        assertEquals(1, p.lossPoint());
        assertEquals(150 - 23 - 1500, p.totalProfit());
    }

    @Test
    void noEligibleCraftReportsZeroCraftsAndMarket() {
        Map<Integer, OrderBook> books = Map.of(MAT, sells(), OUT, buys(lv(50, 100)));
        DepthPlan p = plan(recipe(), crafts(3), books, INSTANT);
        assertEquals(0, p.plannedCount());
        assertEquals(0, p.totalProfit());
        assertEquals(0, p.totalBuyCost());
        assertEquals(DepthPlan.StopReason.MARKET, p.stopReason());
        assertEquals(MAT, p.limitingItemId());
    }

    @Test
    void listingModesKeepUnitQuotesAndIgnoreBooks() {
        List<ResolvedNeed> c = new ArrayList<>();
        for (int i = 0; i < 3; i++) c.add(craft(1, 8, 0));
        DepthPlan p = plan(recipe(), c, Map.of(), LISTING);
        assertEquals(3, p.plannedCount());
        assertEquals(DepthPlan.StopReason.PLAN, p.stopReason());
        assertEquals(300, p.totalSellValue());
        assertEquals(24, p.totalBuyCost());
        assertEquals(300 - 45 - 24, p.totalProfit());
    }

    @Test
    void ownedMaterialsFirstThenBoughtAtDepth() {
        List<ResolvedNeed> c = List.of(craft(0, 0, 5), craft(1, 10, 0), craft(1, 10, 0));
        Map<Integer, OrderBook> books = Map.of(MAT, sells(lv(10, 1), lv(40, 100)), OUT, buys(lv(100, 100)));
        DepthPlan p = plan(recipe(), c, books, INSTANT);
        assertEquals(3, p.plannedCount());
        assertEquals(DepthPlan.StopReason.PLAN, p.stopReason());
        assertEquals(50, p.totalBuyCost()); // purchases start in craft 2: 10 + 40
        assertEquals(300 - 45 - 50 - 5, p.totalProfit());
    }

    @Test
    void expectedYieldIsRoundedDownToWholeUnits() {
        Recipe forge = Recipe.forgeWithExpectedYield(2, OUT, ExpectedYield.of("1.5", 1, 2),
                List.of(CraftTestFixtures.ingredient(MAT, 1)));
        List<ResolvedNeed> c = List.of(craft(0, 10, 0), craft(0, 10, 0), craft(0, 10, 0));
        Map<Integer, OrderBook> books = Map.of(OUT, buys(lv(100, 100)));
        DepthPlan p = plan(forge, c, books, INSTANT);
        assertEquals(3, p.plannedCount());
        assertEquals(400, p.totalSellValue()); // floor(4.5) = 4 units
        assertEquals(400 - 60 - 30, p.totalProfit());
    }

    @Test
    void tieChoosesSmallerCountWithNoGain() {
        List<ResolvedNeed> c = List.of(craft(1, 10, 0), craft(1, 85, 0)); // craft 2 adds 85 net - 85 cost
        DepthPlan p = plan(recipe(), c, Map.of(), LISTING);
        assertEquals(1, p.plannedCount());
        assertEquals(DepthPlan.StopReason.NO_GAIN, p.stopReason());
        assertEquals(75, p.totalProfit());
    }

    @Test
    void firstCraftBreakEvenReportsLargestEligibleCountWithNoGain() {
        // Net of fee 85 per craft (listing sell 100) against a cost of exactly 85: every count breaks even.
        List<ResolvedNeed> c = List.of(craft(1, 85, 0), craft(1, 85, 0), craft(1, 85, 0));
        DepthPlan p = plan(recipe(), c, Map.of(), LISTING);
        assertEquals(3, p.plannedCount());
        assertEquals(DepthPlan.StopReason.NO_GAIN, p.stopReason());
        assertEquals(0, p.lossPoint());
        assertEquals(0, p.totalProfit());
        assertEquals(255, p.totalBuyCost());
    }

    @Test
    void vendorPurchasesAreNeverPricedAtDepth() {
        List<ResolvedNeed> c = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            ResolvedNeed root = new ResolvedNeed(OUT, 1);
            root.setBuyCostCopper(30);
            ResolvedNeed vendor = new ResolvedNeed(MAT, 1);
            vendor.setQtyBought(1);
            vendor.setBuyCostCopper(30);
            vendor.markVendorAcquisition(1, 1);
            root.addChild(vendor);
            c.add(root);
        }
        // The material's book is empty and would block at depth; the vendor cash of 30 per craft stays.
        Map<Integer, OrderBook> books = Map.of(MAT, sells(), OUT, buys(lv(100, 100)));
        DepthPlan p = plan(recipe(), c, books, INSTANT);
        assertEquals(3, p.plannedCount());
        assertEquals(DepthPlan.StopReason.PLAN, p.stopReason());
        assertEquals(90, p.totalBuyCost());
        assertEquals(300 - 45 - 90, p.totalProfit());
    }

    @Test
    void rootSeedReuseFromTheSimulationKeepsReusedUnitsOutOfTheSoldOutput() {
        int gossamer = 800_001, lower = 800_002, dust = 800_003, stone = 800_004;
        Recipe r = Recipe.forgeWithExpectedYield(-1_974_501, gossamer, ExpectedYield.of("18.92", 10, 40), List.of(
                new Ingredient(lower, 250), new Ingredient(gossamer, 1),
                new Ingredient(dust, 5), new Ingredient(stone, 5)));
        Map<Integer, PriceQuote> prices = Map.of(gossamer, new PriceQuote(100, 100),
                lower, new PriceQuote(null, 2), dust, new PriceQuote(null, 20));
        CraftingSettings settings = new CraftingSettings(true, true, 1350, false, false, false).withMysticForge(true);
        PlannerContext context = new PlannerContext(CraftingPlanner.buildRecipesByOutput(List.of(r)),
                prices, settings, Set.of());
        RecipeSimulationResult sim = new RecipeSimulator(new CraftingResolver(true), 250, true)
                .simulateRecipe(r, context, new PlanState(Map.of(stone, 10)));
        assertEquals(2, sim.getAcceptedCrafts().size());
        assertEquals(List.of(0, 1), sim.getReusedSeedAfterEachCraft());

        Map<Integer, OrderBook> books = Map.of(
                gossamer, new OrderBook(List.of(lv(100, 1000)), List.of(lv(100, 1000))),
                lower, sells(lv(2, 10_000)), dust, sells(lv(20, 1000)));
        DepthPlan p = OrderBookDepthPlanner.plan(r, sim.getAcceptedCrafts(), sim.getReusedSeedAfterEachCraft(),
                books, prices, settings, unit());
        assertEquals(2, p.plannedCount());
        // floor(2 * 18.92 - 1 reused seed) = 36 units, not 37
        assertEquals(3600, p.totalSellValue());
    }
}
