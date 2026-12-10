package web;

import application.CraftingProfitService;
import craft.ExpectedYield;
import craft.ForgeProjectPlanner;
import craft.Ingredient;
import craft.MysticForgeCatalog;
import craft.PriceQuote;
import craft.Recipe;
import org.junit.jupiter.api.Test;
import repo.tp.TpPriceRepository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** API shape of midpoint-mean and unknown-quantity Forge recipes (STORY-CRAFT-433). */
class MysticForgeUnknownQuantityApiTest {

    private static final Recipe UNKNOWN = Recipe.forgeUnknownQuantity(-1, 500, 3, List.of(new Ingredient(7, 2)));
    private static final Recipe MIDPOINT = Recipe.forgeWithExpectedYield(-2, 600,
            ExpectedYield.of("4", 1, 7, ExpectedYield.MeanSource.MIDPOINT), List.of(new Ingredient(600, 1)));
    private static final Recipe VERIFIED = Recipe.forgeWithExpectedYield(-3, 700,
            ExpectedYield.of("18.92", 10, 40), List.of(new Ingredient(700, 1)));

    private static final Recipe DISCRETE = Recipe.forgeWithExpectedYield(-6, 800,
            new ExpectedYield(new java.math.BigDecimal("1"), 1, 5, ExpectedYield.MeanSource.DISCRETE,
                    List.of(new ExpectedYield.Amount(1, null, false, false), new ExpectedYield.Amount(5, null, true, false))),
            List.of(new Ingredient(800, 1)));

    @Test
    void expectedAmountsArePresentForDiscreteRowsAndNullOtherwise() throws Exception {
        var catalog = new MysticForgeCatalog(List.of(MIDPOINT, DISCRETE), 0, "test");
        var tp = new TpPriceRepository() {
            @Override public Map<Integer, PriceQuote> loadCurrentTradeableQuotes(Set<Integer> ids) { return Map.of(); }
        };
        var rows = new MysticForgeApiController(null, null, () -> ForgeTestCatalogs.withItems(catalog, Map.of()), tp).recipes().recipes();
        var discrete = rows.stream().filter(r -> r.recipeId() == -6).findFirst().orElseThrow();
        assertEquals("EXPECTED", discrete.outcome());
        assertEquals("DISCRETE", discrete.meanSource());
        assertEquals(2, discrete.expectedAmounts().size());
        assertTrue(discrete.expectedAmounts().get(1).rare());
        assertNull(discrete.expectedAmounts().get(0).chance());
        assertNull(rows.stream().filter(r -> r.recipeId() == -2).findFirst().orElseThrow().expectedAmounts());
    }

    @Test
    void catalogueRowsCarryTheOutcomeMeanSourceAndNoClaimedPriceForUnknownQuantity() throws Exception {
        var catalog = new MysticForgeCatalog(List.of(UNKNOWN, MIDPOINT, VERIFIED), 0, "test");
        Map<Integer, repo.ItemRepository.ItemInfo> items = Map.of(
                500, new repo.ItemRepository.ItemInfo(500, "Wintersday Gift", null, 0, "Container", null),
                600, new repo.ItemRepository.ItemInfo(600, "Odd Tonic", null, 0, "Consumable", null));
        var tp = new TpPriceRepository() {
            @Override public Map<Integer, PriceQuote> loadCurrentTradeableQuotes(Set<Integer> ids) {
                return Map.of(500, new PriceQuote(100, 200), 600, new PriceQuote(10, 20));
            }
        };
        var rows = new MysticForgeApiController(null, null, () -> ForgeTestCatalogs.withItems(catalog, items), tp).recipes().recipes();
        var unknown = rows.stream().filter(r -> r.recipeId() == -1).findFirst().orElseThrow();
        assertEquals("UNKNOWN_QUANTITY", unknown.outcome());
        assertEquals(3, unknown.outputCount(), "only the known minimum");
        assertNull(unknown.expectedMean());
        assertNull(unknown.expectedMax());
        assertNull(unknown.meanSource());
        assertNull(unknown.buyUnitCopper());
        assertNull(unknown.sellUnitCopper());
        assertEquals("OTHER", unknown.category(), "category follows the item type, not MATERIALS");
        assertEquals("https://wiki.guildwars2.com/wiki/Wintersday_Gift", unknown.wikiUrl());
        var midpoint = rows.stream().filter(r -> r.recipeId() == -2).findFirst().orElseThrow();
        assertEquals("EXPECTED", midpoint.outcome());
        assertEquals("4", midpoint.expectedMean());
        assertEquals("MIDPOINT", midpoint.meanSource());
        var verified = rows.stream().filter(r -> r.recipeId() == -3).findFirst().orElseThrow();
        assertEquals("WIKI", verified.meanSource());
    }

    @Test
    void unknownQuantityProjectClaimsNoOutputEconomicsOrCompletionAndCarriesTheWikiUrl() {
        var tp = Map.of(7, new PriceQuote(5, 6), 500, new PriceQuote(900, 1000));
        var project = new ForgeProjectPlanner(List.of(UNKNOWN)).plan(UNKNOWN, 2, true,
                ForgeProjectPlanner.Inventory.shared(Map.of()), ForgeProjectPlanner.Context.NONE, Map.of(), tp);
        var data = new CraftingProfitService.ForgeProjectData(project, true, true, 2, new HashMap<>(), tp, true,
                Map.of(), null, null, List.of(), true, null, "https://wiki.guildwars2.com/wiki/Wintersday_Gifts");
        var dto = MysticForgeApiController.toProject(data, null);
        assertEquals("UNKNOWN_QUANTITY", dto.outcome());
        assertNull(dto.guaranteedOutput());
        assertNull(dto.economics());
        assertNull(dto.comparison());
        assertNull(dto.meanSource());
        assertEquals("https://wiki.guildwars2.com/wiki/Wintersday_Gifts", dto.wikiUrl());
        assertEquals(2, dto.batches());
        assertEquals(4, dto.shopping().getFirst().toAcquire(), "every ingredient is still listed with its shopping row");
        assertEquals(0, dto.tree().needed());
    }

    @Test
    void midpointExpectedProjectCarriesItsMeanSource() {
        var project = new ForgeProjectPlanner(List.of(MIDPOINT)).plan(MIDPOINT, 1, true,
                ForgeProjectPlanner.Inventory.shared(Map.of(600, 1L)), ForgeProjectPlanner.Context.NONE, Map.of(), Map.of());
        var dto = MysticForgeApiController.toProject(new CraftingProfitService.ForgeProjectData(project, false, true, 1,
                new HashMap<>(), Map.of(), true, Map.of(), null, null, List.of(), false, "MIDPOINT", "https://w/x"), null);
        assertEquals("EXPECTED", dto.outcome());
        assertEquals("MIDPOINT", dto.meanSource());
    }
}
