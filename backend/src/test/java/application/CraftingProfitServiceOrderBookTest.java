package application;

import craft.CraftResult;
import craft.CraftingGraph;
import craft.CraftingPlanner;
import craft.CraftingSettings;
import craft.DepthPlan;
import craft.Ingredient;
import craft.OrderBookResult;
import craft.PriceQuote;
import craft.Recipe;
import domain.tp.OrderBook;
import model.AccountScope;
import org.junit.jupiter.api.Test;
import repo.CharacterRepository;
import repo.CraftingGraphCache;
import repo.DiscChoice;
import repo.InventoryRepository;
import repo.ItemRepository;
import repo.RecipeRepository;
import repo.tp.TpPriceRepository;

import java.sql.Connection;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * STORY-APP-016: Crafting Profit rows priced at order-book depth. Hand-specified fixture: every recipe makes one
 * output (101..106) from one ingredient (201..206); every output has unit bid 100 (instant sell, 15% fee) and every
 * ingredient unit ask 10 (instant buy), except recipe 5's output (bid 5). Budget 1000 copper, so a plain row
 * could craft 100 times. Account owns 3 of ingredient 204, whose bid is 1.
 */
class CraftingProfitServiceOrderBookTest {

    private static final AccountScope SCOPE = AccountScope.of(UUID.fromString("10000000-0000-0000-0000-00000000000a"));
    private static final CraftingSettings SETTINGS = new CraftingSettings(true, true, 1000, false, false, false);

    private static Recipe recipe(int n) {
        return new Recipe(n, 100 + n, 1, 100, "Artificer", List.of(new Ingredient(200 + n, 1)));
    }

    private static final List<Recipe> RECIPES = List.of(recipe(1), recipe(2), recipe(3), recipe(4), recipe(5), recipe(6));

    private static OrderBook.Stored book(int item, long[] sellCum, int[] sellPrice, long[] buyCum, int[] buyPrice,
                                         boolean none) {
        List<Long> sc = new ArrayList<>(); for (long v : sellCum) sc.add(v);
        List<Integer> sp = new ArrayList<>(); for (int v : sellPrice) sp.add(v);
        List<Long> bc = new ArrayList<>(); for (long v : buyCum) bc.add(v);
        List<Integer> bp = new ArrayList<>(); for (int v : buyPrice) bp.add(v);
        return new OrderBook.Stored(new OrderBook(item, bc, bp, sc, sp, none), Instant.parse("2026-01-01T00:00:00Z"), true);
    }

    /** Deep buy orders at 100 for an output; sell listings of an ingredient as given. */
    private static OrderBook.Stored output(int item) {
        return book(item, new long[0], new int[0], new long[]{1000}, new int[]{100}, false);
    }

    private static OrderBook.Stored ingredient(int item, long[] cum, int[] price) {
        return book(item, cum, price, new long[0], new int[0], false);
    }

    private static Map<Integer, OrderBook.Stored> books() {
        Map<Integer, OrderBook.Stored> m = new HashMap<>();
        for (int n : new int[]{1, 2, 3, 4, 5}) m.put(100 + n, output(100 + n));
        m.put(201, ingredient(201, new long[]{4, 100}, new int[]{10, 200}));   // loss at craft 5
        m.put(202, ingredient(202, new long[]{6}, new int[]{10}));            // market ends after 6 units
        m.put(203, ingredient(203, new long[]{100}, new int[]{500}));          // every craft loses
        m.put(204, ingredient(204, new long[]{2}, new int[]{500}));            // owned crafts profit, bought lose
        m.put(205, ingredient(205, new long[]{100}, new int[]{10}));
        return m; // 106 and 206 are not stored: recipe 6 is LOADING
    }

    private static Map<Integer, CraftResult> reload(CraftingProfitService.OrderBookSource source) throws Exception {
        CraftingProfitService svc = service(source);
        return svc.reload(DiscChoice.all(), SETTINGS).resultsByRecipeId();
    }

    @Test
    void profitableRowsArePricedAtDepthWithEachStopReason() throws Exception {
        Map<Integer, CraftResult> r = reload((con, ids) -> books());

        CraftResult capped = r.get(1);
        assertEquals(OrderBookResult.State.APPLIED, capped.orderBook.state());
        DepthPlan loss = capped.orderBook.plan();
        assertEquals(4, loss.plannedCount());
        assertEquals(100, loss.possibleCount());
        assertEquals(DepthPlan.StopReason.LOSS, loss.stopReason());
        assertEquals(5, loss.lossPoint());
        // 4 crafts: buy 4 x 10, sell 4 x 100 gross, fee 15% of 400 = 60 -> 300
        assertEquals(40, loss.totalBuyCost());
        assertEquals(400, loss.totalSellValue());
        assertEquals(300, loss.totalProfit());
        assertEquals(4, capped.craftableCount, "reported count is the planned count");
        assertEquals(300, capped.totalProfitCopper);
        assertEquals(400, capped.totalSellValueCopper);
        assertEquals(40, capped.buyCostCopper);
        assertEquals(75, capped.profitCopper, "per-craft profit stays at the unit quotes: 100 - 15 - 10");
        assertEquals(100, capped.revenueCopper, "per-craft revenue stays at the unit quote");
        assertEquals(Map.of(201, 4), capped.missingToBuy, "shopping list covers the planned count only");

        DepthPlan market = r.get(2).orderBook.plan();
        assertEquals(6, market.plannedCount());
        assertEquals(DepthPlan.StopReason.MARKET, market.stopReason());
        assertEquals(202, market.limitingItemId());
        assertEquals(450, market.totalProfit(), "600 gross - 90 fee - 60 cost");
        assertEquals(6, r.get(2).craftableCount);
    }

    @Test
    void lossRowKeepsItsCraftableCountWithNegativeTotals() throws Exception {
        CraftResult row = reload((con, ids) -> books()).get(3);

        assertEquals(OrderBookResult.State.APPLIED, row.orderBook.state());
        DepthPlan plan = row.orderBook.plan();
        // each craft costs 500 against 85 net: the budget of 1000 allows 2 crafts, never 0
        assertEquals(2, plan.plannedCount());
        assertEquals(DepthPlan.StopReason.LOSS, plan.stopReason());
        assertEquals(1, plan.lossPoint());
        assertEquals(2, row.craftableCount);
        assertEquals(-830, row.totalProfitCopper, "200 gross - 30 fee - 1000 cost");
        assertEquals(1000, row.buyCostCopper);
    }

    @Test
    void rowWithNegativeTotalButPositiveProfitPerCraftIsPricedAtDepth() throws Exception {
        CraftResult unit = reload(null).get(4);
        assertTrue(unit.profitCopper > 0 && unit.totalProfitCopper < 0,
                "fixture: first craft uses owned stock and profits, later bought crafts lose at the unit quotes");

        CraftResult row = reload((con, ids) -> books()).get(4);

        assertEquals(OrderBookResult.State.APPLIED, row.orderBook.state());
        assertEquals(3, row.orderBook.plan().plannedCount(), "the three owned crafts only");
        assertEquals(unit.craftableCount, row.orderBook.plan().possibleCount());
        assertTrue(row.totalProfitCopper > 0);
    }

    @Test
    void unprofitableRowIsNotNeededAndRowWithoutStoredBookIsLoadingAtTheUnitQuotes() throws Exception {
        Map<Integer, CraftResult> unitRows = reload(null);
        Map<Integer, CraftResult> r = reload((con, ids) -> books());

        assertNull(r.get(5).orderBook, "recipe 5 sells at bid 5 for ingredients costing 10: outside AC-OB-1, NOT_NEEDED");
        CraftResult loading = r.get(6);
        assertEquals(OrderBookResult.State.LOADING, loading.orderBook.state());
        assertNull(loading.orderBook.plan());
        assertEquals(Set.of(106, 206), loading.orderBook.itemIds());
        assertEquals(unitRows.get(6).craftableCount, loading.craftableCount);
        assertEquals(unitRows.get(6).totalProfitCopper, loading.totalProfitCopper);
    }

    @Test
    void bookWithoutListingsMakesTheRowUnavailableAtTheUnitQuotes() throws Exception {
        Map<Integer, OrderBook.Stored> stored = books();
        stored.put(202, book(202, new long[0], new int[0], new long[0], new int[0], true));
        CraftResult unit = reload(null).get(2);

        CraftResult row = reload((con, ids) -> stored).get(2);

        assertEquals(OrderBookResult.State.UNAVAILABLE, row.orderBook.state());
        assertEquals(unit.craftableCount, row.craftableCount);
        assertEquals(unit.totalProfitCopper, row.totalProfitCopper);
    }

    @Test
    void booksVersionIdentifiesExactlyTheBooksOfOneRow() throws Exception {
        Map<Integer, CraftResult> before = reload((con, ids) -> books());
        Map<Integer, OrderBook.Stored> changed = books();
        changed.put(201, ingredient(201, new long[]{2, 100}, new int[]{10, 200})); // a book of row 1 only
        Map<Integer, CraftResult> after = reload((con, ids) -> changed);

        assertNotEquals(before.get(1).orderBook.booksVersion(), after.get(1).orderBook.booksVersion(),
                "row 1 needed book 201, so its version changes and its planned count may differ");
        assertEquals(before.get(2).orderBook.booksVersion(), after.get(2).orderBook.booksVersion(),
                "row 2 does not need book 201");
        assertFalse(before.get(1).orderBook.booksVersion().isEmpty());
        for (CraftResult notNeeded : before.values()) {
            if (notNeeded.orderBook != null && notNeeded.orderBook.state() == OrderBookResult.State.NOT_NEEDED) {
                assertEquals("", notNeeded.orderBook.booksVersion());
            }
        }
    }

    @Test
    void detailCarriesTheSameBooksVersionAsItsTableRow() throws Exception {
        CraftingProfitService svc = service((con, ids) -> books());
        String rowVersion = svc.reload(DiscChoice.all(), SETTINGS).resultsByRecipeId().get(1).orderBook.booksVersion();
        assertEquals(rowVersion, svc.resolveDetail(1, DiscChoice.all(), SETTINGS).row().orderBook.booksVersion());
    }

    @Test
    void detailExplainsThePlannedCountNotThePossibleCountAndCarriesTheRowBlock() throws Exception {
        CraftingResolutionDetail detail = service((con, ids) -> books()).resolveDetail(1, DiscChoice.all(), SETTINGS);

        assertEquals(4, detail.row().craftableCount);
        assertEquals(DepthPlan.StopReason.LOSS, detail.row().orderBook.plan().stopReason());
        assertEquals(4, detail.explanation().outputQuantity(), "4 planned crafts of one output, not 100");
    }

    @Test
    void zeroCountDepthPlanExplainsZeroCraftsWithoutReplayingAUnitQuoteCraft() throws Exception {
        Map<Integer, OrderBook.Stored> none = books();
        none.put(202, ingredient(202, new long[0], new int[0])); // listed book with no units: market ends before craft 1
        CraftingProfitService svc = service((con, ids) -> none);
        CraftResult row = svc.reload(DiscChoice.all(), SETTINGS).resultsByRecipeId().get(2);
        assertEquals(OrderBookResult.State.APPLIED, row.orderBook.state());
        assertEquals(0, row.craftableCount);
        assertEquals(DepthPlan.StopReason.MARKET, row.orderBook.plan().stopReason());

        CraftingResolutionDetail detail = svc.resolveDetail(2, DiscChoice.all(), SETTINGS);
        assertEquals(0, detail.row().craftableCount);
        assertEquals(0, detail.explanation().outputQuantity());
        assertNull(detail.explanation().root(), "no successful tree for zero crafts");
        assertEquals(DepthPlan.StopReason.MARKET, detail.row().orderBook.plan().stopReason());
    }

    @Test
    void emptyBookMakesARowUnavailableEvenWhileAnotherBookIsStillMissing() throws Exception {
        // AC-OB-10: recipe 6 needs 106 and 206; 106 is empty, 206 is not stored yet.
        Map<Integer, OrderBook.Stored> stored = books();
        stored.put(106, book(106, new long[0], new int[0], new long[0], new int[0], true));
        CraftResult unit = reload(null).get(6);

        CraftResult row = reload((con, ids) -> stored).get(6);

        assertEquals(OrderBookResult.State.UNAVAILABLE, row.orderBook.state());
        assertEquals(unit.craftableCount, row.craftableCount);
        assertEquals(unit.totalProfitCopper, row.totalProfitCopper);

        stored.put(206, ingredient(206, new long[]{100}, new int[]{10}));
        assertEquals(OrderBookResult.State.UNAVAILABLE, reload((con, ids) -> stored).get(6).orderBook.state(),
                "the missing book arriving later cannot change the outcome");
    }

    @Test
    void unobtainableBookMakesARowUnavailableWhileOnlyMissingBooksStayLoading() throws Exception {
        // 106 is stored and usable, 206 is missing: LOADING, but UNAVAILABLE once retrieval has failed.
        Map<Integer, OrderBook.Stored> stored = books();
        stored.put(106, output(106));
        assertEquals(OrderBookResult.State.LOADING, reload((con, ids) -> stored).get(6).orderBook.state());
        CraftResult failed = service((con, ids) -> stored).withOrderBookRetrievalFailed(true)
                .reload(DiscChoice.all(), SETTINGS).resultsByRecipeId().get(6);
        assertEquals(OrderBookResult.State.UNAVAILABLE, failed.orderBook.state());

        // one empty book plus one missing book after a failed retrieval is UNAVAILABLE as well
        stored.put(106, book(106, new long[0], new int[0], new long[0], new int[0], true));
        CraftResult mixed = service((con, ids) -> stored).withOrderBookRetrievalFailed(true)
                .reload(DiscChoice.all(), SETTINGS).resultsByRecipeId().get(6);
        assertEquals(OrderBookResult.State.UNAVAILABLE, mixed.orderBook.state());
    }

    @Test
    void failedRetrievalMakesAStillMissingBookUnavailableAtTheUnitQuotes() throws Exception {
        CraftingProfitService.OrderBookSource source = (con, ids) -> books();
        CraftResult unit = reload(null).get(6);
        CraftResult row = service(source).withOrderBookRetrievalFailed(true)
                .reload(DiscChoice.all(), SETTINGS).resultsByRecipeId().get(6);
        assertEquals(OrderBookResult.State.UNAVAILABLE, row.orderBook.state());
        assertEquals(unit.craftableCount, row.craftableCount);
        assertEquals(unit.totalProfitCopper, row.totalProfitCopper);
        // the next successful refresh stores the book and the row is priced again
        Map<Integer, OrderBook.Stored> arrived = books();
        arrived.put(106, output(106));
        arrived.put(206, ingredient(206, new long[]{100}, new int[]{10}));
        CraftResult after = service((con, ids) -> arrived).reload(DiscChoice.all(), SETTINGS).resultsByRecipeId().get(6);
        assertEquals(OrderBookResult.State.APPLIED, after.orderBook.state());
    }

    @Test
    void tableAndDetailIdentitiesCompareOnTheInputsNotOnWhichBooksTheRowsNeeded() {
        var tableBooks = new CalculationFreshness.PriceCoverage(4, 4, 0, 0, null, null, true, "t");
        var detailBooks = new CalculationFreshness.PriceCoverage(2, 2, 0, 0, null, null, true, "d");
        CalculationInputVersions table = versions().withOrderBooks(tableBooks, Set.of());
        CalculationInputVersions detail = versions().withOrderBooks(detailBooks, Set.of());

        assertNotEquals(table.calculationId(), detail.calculationId());
        assertEquals(detail.inputsId(), CalculationInputVersions.inputsPart(table.calculationId()));
        assertEquals(versions().calculationId(), versions().inputsId(), "no books needed: id has no book part");
        assertNotEquals(versions().inputsId(), CalculationInputVersions.inputsPart(
                versionsAt("2026-12-01T12:05:00Z").calculationId()), "a changed account input still differs");
    }

    private static CalculationInputVersions versionsAt(String instant) {
        Instant now = Instant.parse(instant);
        Map<String, Instant> v = new HashMap<>();
        for (String s : CalculationInputVersions.REQUIRED_ACCOUNT_SOURCES) v.put(s, now);
        return new CalculationInputVersions("acc", v, Map.of(), CalculationFreshness.PriceCoverage.none(),
                java.time.Duration.ofMinutes(15), now);
    }

    @Test
    void timingBeforeAndAfter() throws Exception {
        reload(null);
        reload((con, ids) -> books());
        long t0 = System.nanoTime();
        for (int i = 0; i < 20; i++) reload(null);
        long t1 = System.nanoTime();
        for (int i = 0; i < 20; i++) reload((con, ids) -> books());
        long t2 = System.nanoTime();
        System.out.printf("ORDERBOOK-TIMING without depth %.2f ms, with depth %.2f ms per 6-row calculation%n",
                (t1 - t0) / 20e6, (t2 - t1) / 20e6);
    }

    // ---------- fixtures ----------

    @Test
    void depthOnlyFollowUpOfAProvisionalPlanGivesTheRowsOfAFullRecalculation() throws Exception {
        // First answer: no books stored yet, every eligible row is LOADING. Then the books arrive.
        CraftingProfitService first = service((con, ids) -> Map.of());
        first.reload(DiscChoice.all(), SETTINGS);
        CraftingProfitService.Planned planned = first.lastPlanned();
        assertTrue(first.lastStageTimes().planNanos() > 0);

        CraftingProfitService followUp = service((con, ids) -> books());
        Map<Integer, CraftResult> depthOnly = followUp.reloadDepth(planned, SETTINGS).resultsByRecipeId();
        Map<Integer, CraftResult> full = reload((con, ids) -> books());

        assertEquals(full.keySet(), depthOnly.keySet());
        for (Integer id : full.keySet()) {
            CraftResult a = full.get(id);
            CraftResult b = depthOnly.get(id);
            assertEquals(a.orderBook == null, b.orderBook == null, "block of recipe " + id);
            if (a.orderBook != null) {
                assertEquals(a.orderBook.state(), b.orderBook.state(), "state of recipe " + id);
                assertEquals(a.orderBook.booksVersion(), b.orderBook.booksVersion(), "books of recipe " + id);
            }
            assertEquals(a.craftableCount, b.craftableCount, "count of recipe " + id);
            assertEquals(a.totalProfitCopper, b.totalProfitCopper, "profit of recipe " + id);
            assertEquals(a.buyCostCopper, b.buyCostCopper, "cost of recipe " + id);
            assertEquals(a.missingToBuy, b.missingToBuy, "shopping list of recipe " + id);
        }
        assertEquals(OrderBookResult.State.APPLIED, depthOnly.get(1).orderBook.state());
        assertEquals(0, followUp.lastStageTimes().planNanos(), "the follow-up plans nothing");
        assertNull(followUp.lastPlanned());
    }

    private static CraftingProfitService service(CraftingProfitService.OrderBookSource source) {
        CraftingProfitService svc = new CraftingProfitService(new Recipes(), new Inventory(), new Quotes(),
                new Items(), new Characters(), new FixedGraphCache(), new CraftingPlanner(), session());
        return source == null ? svc : svc.withOrderBooks(source);
    }

    private static ProfitInputSession session() {
        Connection con = (Connection) java.lang.reflect.Proxy.newProxyInstance(
                Connection.class.getClassLoader(), new Class<?>[]{Connection.class}, (p, m, a) -> null);
        try {
            var c = ProfitInputSession.class.getDeclaredConstructor(Connection.class, AccountScope.class);
            c.setAccessible(true);
            return c.newInstance(con, SCOPE);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static final class Recipes extends RecipeRepository {
        @Override public List<Recipe> loadRecipes(Connection con, AccountScope scope, String discipline) {
            return RECIPES;
        }
    }

    private static final class Inventory extends InventoryRepository {
        @Override public CoordinatedInventory loadOwnedInventoryForCharacters(Connection con, AccountScope scope,
                                                                              Set<String> names) {
            return new CoordinatedInventory(Map.of(204, 3), Map.of(), Map.of());
        }
    }

    private static final class Characters extends CharacterRepository {
        @Override public List<DiscRow> loadAllCharacterCrafting(Connection con, AccountScope scope) {
            return List.of(new DiscRow("Aria", "Artificer", 400, true));
        }
    }

    private static final class Quotes extends TpPriceRepository {
        @Override public Map<Integer, PriceQuote> loadTpQuotes(Connection con, Set<Integer> ids) {
            Map<Integer, PriceQuote> q = new HashMap<>();
            for (int n = 1; n <= 6; n++) {
                q.put(100 + n, new PriceQuote(n == 5 ? 5 : 100, 200));
                q.put(200 + n, new PriceQuote(n == 4 ? 1 : 5, n == 4 ? 500 : 10));
            }
            return q;
        }
    }

    private static final class Items extends ItemRepository {
        @Override public Map<Integer, ItemInfo> loadItems(Connection con, Set<Integer> ids) {
            return Map.of();
        }
    }

    private static final class FixedGraphCache extends CraftingGraphCache {
        FixedGraphCache() {
            super(new RecipeRepository());
        }
        @Override public CraftingGraph load() {
            return new CraftingGraph(RECIPES);
        }
        @Override public CraftingGraph loadForSnapshot(Connection con) {
            return load();
        }
    }

    @Test
    void orderBookArrivalChangesTheCalculationIdentityAndMissingBooksKeepTheResultProvisional() {
        var missing = new CalculationFreshness.PriceCoverage(2, 1, 0, 1, null, null, false, "v1");
        var arrived = new CalculationFreshness.PriceCoverage(2, 2, 0, 0, null, null, true, "v2");
        CalculationInputVersions without = versions();
        CalculationInputVersions loading = versions().withOrderBooks(missing, Set.of(206));
        CalculationInputVersions loaded = versions().withOrderBooks(arrived, Set.of());

        assertNotEquals(loading.calculationId(), loaded.calculationId());
        assertNotEquals(without.calculationId(), loading.calculationId());
        assertEquals(Set.of(206), loading.orderBookPendingIds());
        assertTrue(!loading.orderBooksCovered() && !loading.confirmedCurrent());
        assertTrue(loaded.orderBooksCovered());
    }

    private static CalculationInputVersions versions() {
        Instant now = Instant.parse("2026-12-01T12:00:00Z");
        Map<String, Instant> v = new HashMap<>();
        for (String s : CalculationInputVersions.REQUIRED_ACCOUNT_SOURCES) v.put(s, now);
        return new CalculationInputVersions("acc", v, Map.of(), CalculationFreshness.PriceCoverage.none(),
                java.time.Duration.ofMinutes(15), now);
    }

    private static List<String> warnsWhile(Runnable body) {
        ch.qos.logback.classic.Logger logger = (ch.qos.logback.classic.Logger)
                org.slf4j.LoggerFactory.getLogger(CraftingProfitService.class);
        ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender =
                new ch.qos.logback.core.read.ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            body.run();
        } finally {
            logger.detachAppender(appender);
        }
        return appender.list.stream().filter(e -> e.getLevel() == ch.qos.logback.classic.Level.WARN)
                .map(ch.qos.logback.classic.spi.ILoggingEvent::getFormattedMessage).toList();
    }

    @Test
    void noListingsRowLogsOneWarnNamingTheItem() {
        Map<Integer, OrderBook.Stored> stored = books();
        stored.put(202, book(202, new long[0], new int[0], new long[0], new int[0], true));
        List<String> warns = warnsWhile(() -> {
            try { reload((con, ids) -> stored); } catch (Exception e) { throw new AssertionError(e); }
        });
        assertEquals(1, warns.size());
        assertTrue(warns.get(0).contains("noListings=1 items=[202]"), warns.get(0));
    }

    @Test
    void failedRetrievalRowLogsOneWarnNamingTheMissingItems() {
        List<String> warns = warnsWhile(() -> {
            try {
                service((con, ids) -> books()).withOrderBookRetrievalFailed(true)
                        .reload(DiscChoice.all(), SETTINGS);
            } catch (Exception e) { throw new AssertionError(e); }
        });
        assertEquals(1, warns.size());
        assertTrue(warns.get(0).contains("retrievalFailed=1 missingItems=[106, 206]"), warns.get(0));
    }

    @Test
    void healthyPassLogsNoWarn() {
        List<String> warns = warnsWhile(() -> {
            try { service((con, ids) -> books()).reload(DiscChoice.all(), SETTINGS); } catch (Exception e) { throw new AssertionError(e); }
        });
        // recipe 6 is loading (not failed): no UNAVAILABLE row, so no line
        assertEquals(List.of(), warns);
    }
}
