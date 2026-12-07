package web;

import craft.Ingredient;
import craft.MysticForgeCatalog;
import craft.PriceQuote;
import craft.Recipe;
import craft.RecipeSource;
import org.junit.jupiter.api.Test;
import repo.tp.TpPriceRepository;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The summary reads item facts from the catalogue only: it has no item-API, task or items-table dependency to call. */
class ForgeItemSummaryApiControllerTest {
    private static ForgeItemSummaryApiController controller(Map<Integer, MysticForgeCatalog.CatalogItem> items) {
        Recipe r = new Recipe(-1, 106941, 1, 0, "", List.of(new Ingredient(1, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        Recipe w = new Recipe(-2, 500, 1, 0, "", List.of(new Ingredient(1, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        var catalog = new MysticForgeCatalog(List.of(r, w), Map.of(), new MysticForgeCatalog.Coverage(2, 2, 2, 0, Map.of()),
                "src", "lic", "ok", items);
        return new ForgeItemSummaryApiController(() -> catalog, new TpPriceRepository() {
            @Override public Map<Integer, PriceQuote> loadCurrentTradeableQuotes(Set<Integer> ids) {
                return Map.of(500, new PriceQuote(100, 200));
            }
        });
    }

    @Test
    void summaryUsesTheCatalogueItemAndIsNeverCompleting() throws Exception {
        var out = controller(Map.of(500, new MysticForgeCatalog.CatalogItem("Wing", "i", "Legendary", "Weapon", "LongBow", null, "API")))
                .summary(500);
        assertEquals("Weapon", out.item().type());
        assertEquals("LongBow", out.item().subtype());
        assertEquals("Legendary", out.item().rarity());
        assertEquals(200, out.instantBuyCopper());
        assertEquals(100, out.instantSellCopper());
        assertFalse(out.completing());
    }

    @Test
    void armorSummaryCarriesTheCatalogueWeightClass() throws Exception {
        var out = controller(Map.of(500, new MysticForgeCatalog.CatalogItem("Gloves", "i", "Ascended", "Armor", "Gloves", "Heavy", "API")))
                .summary(500);
        assertEquals("Heavy", out.item().weightClass());
    }

    @Test
    void itemWithNullFieldsYieldsASummaryWithNullFieldsNotAnError() throws Exception {
        var out = controller(Map.of(106941, new MysticForgeCatalog.CatalogItem(null, null, null, null, null, null, "WIKI")))
                .summary(106941);
        assertTrue(out.item() != null);
        assertNull(out.item().type());
        assertNull(out.item().subtype());
        assertNull(out.item().rarity());
        assertNull(out.instantBuyCopper());
        assertFalse(out.completing());
    }

    @Test
    void nonForgeOutputIsStillRejected() {
        assertThrows(ApiValidationException.class, () -> controller(Map.of()).summary(999));
    }
}
