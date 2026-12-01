package web;

import craft.CraftResult;
import craft.DepthPlan;
import craft.Ingredient;
import craft.OrderBookResult;
import craft.Recipe;
import org.junit.jupiter.api.Test;
import web.dto.CraftingRowDto;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** STORY-APP-016: the row DTO carries the order-book block and the reported (depth) values. */
class CraftingRowMapperOrderBookTest {

    private static final Recipe RECIPE = new Recipe(1, 101, 1, 100, "Artificer", List.of(new Ingredient(201, 1)));

    private static CraftResult unit() {
        return new CraftResult(101, "Artificer", 100, Map.of(), Map.of(), 1000, 0, 100, 75, 7500, 10000, null,
                craft.BlockedReason.NONE);
    }

    @Test
    void appliedRowReportsPlannedCountDepthTotalsAndStopReason() {
        DepthPlan plan = new DepthPlan(4, 100, 40, 400, 300, DepthPlan.StopReason.LOSS, 5, null);
        CraftResult row = CraftResult.atDepth(unit(), plan, Set.of(101, 201));

        CraftingRowDto dto = CraftingRowMapper.toRow(RECIPE, row, Map.of(), Map.of());

        assertEquals(4, dto.craftableCount());
        assertEquals(40, dto.buyCostCopper());
        assertEquals(400, dto.totalSellValueCopper());
        assertEquals(300, dto.totalProfitCopper());
        assertEquals(75, dto.profitCopper());
        assertEquals("APPLIED", dto.orderBook().state());
        assertEquals(4, dto.orderBook().plannedCount());
        assertEquals(100, dto.orderBook().possibleCount());
        assertEquals(300L, dto.orderBook().totalProfitCopper());
        assertEquals("LOSS", dto.orderBook().stopReason());
        assertEquals(5, dto.orderBook().lossPoint());
    }

    @Test
    void everyBlockCarriesTheVersionOfExactlyTheBooksItNeeded() {
        CraftingRowDto loading = CraftingRowMapper.toRow(RECIPE,
                unit().withOrderBook(OrderBookResult.loading(Set.of(201)).withBooksVersion("v-loading")), Map.of(), Map.of());
        assertEquals("v-loading", loading.orderBook().booksVersion());
        DepthPlan plan = new DepthPlan(4, 100, 40, 400, 300, DepthPlan.StopReason.LOSS, 5, null);
        CraftResult applied = CraftResult.atDepth(unit(), plan, Set.of(201));
        applied.orderBook = applied.orderBook.withBooksVersion("v-applied");
        assertEquals("v-applied", CraftingRowMapper.toRow(RECIPE, applied, Map.of(), Map.of()).orderBook().booksVersion());
        assertEquals("", CraftingRowMapper.toRow(RECIPE, unit(), Map.of(), Map.of()).orderBook().booksVersion());
    }

    @Test
    void loadingUnavailableAndUnconsideredRowsCarryOnlyTheirState() {
        CraftingRowDto loading = CraftingRowMapper.toRow(RECIPE,
                unit().withOrderBook(OrderBookResult.loading(Set.of(201))), Map.of(), Map.of());
        assertEquals("LOADING", loading.orderBook().state());
        assertNull(loading.orderBook().plannedCount());
        assertEquals(100, loading.craftableCount());

        assertEquals("UNAVAILABLE", CraftingRowMapper.toRow(RECIPE,
                unit().withOrderBook(OrderBookResult.unavailable(Set.of())), Map.of(), Map.of()).orderBook().state());
        assertEquals("NOT_NEEDED", CraftingRowMapper.toRow(RECIPE, unit(), Map.of(), Map.of()).orderBook().state());
        assertEquals("NOT_NEEDED", CraftingRowMapper.toRow(RECIPE, null, Map.of(), Map.of()).orderBook().state());
    }
}
