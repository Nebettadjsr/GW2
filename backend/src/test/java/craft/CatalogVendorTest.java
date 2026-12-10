package craft;

import org.junit.jupiter.api.Test;
import parser.MysticForgeCatalogLoader;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Catalogue coin vendors: the first coin-only vendor's price, verified facts win, text names one or various vendors. */
class CatalogVendorTest {

    private static final int ROOT_OUT = 900_000, STEIN = 8596, KARMA_ITEM = 900_001, WINE = 19663, CRAFTED = 900_002, ORDINARY = 900_003;

    private static ItemAcquisition vendor(String name, String link, ItemAcquisition.Cost... cost) {
        return new ItemAcquisition("VENDOR", name, link, null, null, List.of(), null, List.of(cost), List.of(), null, null, false);
    }

    private static ItemAcquisition.Cost coin(int count, String name) {
        return new ItemAcquisition.Cost(count, name, "https://w/Coin", null);
    }

    private static MysticForgeCatalog catalog() {
        Map<Integer, List<ItemAcquisition>> acq = new java.util.LinkedHashMap<>();
        acq.put(STEIN, List.of(
                vendor("Karma Dealer", "https://w/K", new ItemAcquisition.Cost(5, "Karma", "https://w/Karma", null)),
                vendor("Asmund", "https://w/Asmund#vendor1", coin(24, "Copper coin")),
                vendor("Cheaper", "https://w/Cheaper", coin(16, "Copper coin"))));
        acq.put(KARMA_ITEM, List.of(vendor("Karma Dealer", "https://w/K", new ItemAcquisition.Cost(5, "Karma", "https://w/Karma", null))));
        acq.put(WINE, List.of(vendor("Miyani", "https://w/Miyani", coin(1, "Gold coin"))));
        acq.put(CRAFTED, List.of(vendor("Single", "https://w/Single", coin(1, "Silver coin"), coin(5, "Copper coin"))));
        Map<Integer, MysticForgeCatalog.CatalogItem> items = Map.of(
                STEIN, new MysticForgeCatalog.CatalogItem("Stein of Highlander Beer", null, null, null, null, null, "API"),
                CRAFTED, new MysticForgeCatalog.CatalogItem("Crafted Thing", null, null, null, null, null, "API"));
        return new MysticForgeCatalog(List.of(), Map.of(), new MysticForgeCatalog.Coverage(0, 0, 0, 0, Map.of()), "", "",
                MysticForgeCatalog.STATUS_OK, items, acq);
    }

    private static Recipe root(int item, int count) {
        return new Recipe(-900_001, ROOT_OUT, 1, 0, "", List.of(new Ingredient(item, count)), List.of(), RecipeSource.MYSTIC_FORGE);
    }

    private static ForgeProjectPlanner.Project plan(Recipe root, List<Recipe> extra, Map<Integer, PriceQuote> prices,
                                                    Map<Integer, String> texts) {
        List<Recipe> all = new ArrayList<>(extra);
        all.add(root);
        return new ForgeProjectPlanner(all, LegacyForge.SETTINGS, texts).plan(root, 1, false,
                new ForgeProjectPlanner.Inventory(Map.of(), Map.of(), Map.of()), ForgeProjectPlanner.Context.NONE, null, prices,
                LegacyForge.SETTINGS);
    }

    @Test
    void firstCoinOnlyVendorIsThePriceAndVerifiedFactsAndNonCoinCostsAreSkipped() {
        var offers = CatalogVendors.offers(catalog());
        assertEquals(24, offers.get(STEIN).copper(), "first coin-only vendor, not the cheapest 16c");
        assertEquals(105, offers.get(CRAFTED).copper());
        assertNull(offers.get(KARMA_ITEM), "Karma cost stays unpriced");
        assertNull(offers.get(WINE), "VendorAcquisitions keeps its verified 2504c");
        assertEquals(-(1_200_000_000 + STEIN), offers.get(STEIN).recipe().recipeId);
        assertTrue(1_200_000_000 > VendorAcquisitions.ID_BASE);
    }

    @Test
    void vendorOnlyIngredientIsBoughtAtTheFirstVendorPriceAndCountsInTheCost() {
        var offers = CatalogVendors.offers(catalog());
        var p = plan(root(STEIN, 3), List.of(offers.get(STEIN).recipe()), Map.of(), Map.of(STEIN, offers.get(STEIN).merchantText()));
        assertEquals(72, p.knownCopper());
        assertTrue(p.unpricedItemIds().isEmpty());
        assertEquals(1, p.vendorPurchases().size());
        assertEquals(3, p.vendorPurchases().get(0).purchases());
    }

    @Test
    void ingredientWithoutAVendorProducerStaysUnpricedAndATradingPostItemUsesItsPrice() {
        var unpriced = plan(root(KARMA_ITEM, 1), List.of(), Map.of(), Map.of());
        assertEquals(List.of(KARMA_ITEM), unpriced.unpricedItemIds());
        var tp = plan(root(STEIN, 3), List.of(), Map.of(STEIN, new PriceQuote(10, 5)), Map.of());
        assertEquals(15, tp.knownCopper(), "3 units at the instant-buy price 5");
        assertTrue(tp.vendorPurchases().isEmpty());
    }

    @Test
    void itemWithAnOrdinaryRecipeKeepsCrafting() {
        Recipe ordinary = new Recipe(55, CRAFTED, 1, 0, "", List.of(new Ingredient(ORDINARY, 1)), List.of(), RecipeSource.ORDINARY);
        var offer = CatalogVendors.offers(catalog()).get(CRAFTED);
        var p = plan(root(CRAFTED, 1), List.of(offer.recipe(), ordinary), Map.of(ORDINARY, new PriceQuote(7, 3)), Map.of());
        assertTrue(p.vendorPurchases().isEmpty());
        assertEquals(3, p.knownCopper());
    }

    @Test
    void merchantTextNamesOneVendorOrVariousVendorsWithTheItemWikiLink() {
        var offers = CatalogVendors.offers(catalog());
        assertEquals("Various vendors: 24 copper each. https://wiki.guildwars2.com/wiki/Stein_of_Highlander_Beer",
                offers.get(STEIN).merchantText());
        assertEquals("Single: 105 copper each. https://w/Single", offers.get(CRAFTED).merchantText());
        var p = plan(root(STEIN, 1), List.of(offers.get(STEIN).recipe()), Map.of(), Map.of(STEIN, offers.get(STEIN).merchantText()));
        assertEquals(offers.get(STEIN).merchantText(), p.vendorPurchases().get(0).hint());
    }

    @Test
    void bundledCatalogueGivesSteinItsAsmundPriceAndNoPlaceholdersRemain() {
        var c = MysticForgeCatalogLoader.bundled();
        var stein = CatalogVendors.offers(c).get(STEIN);
        assertEquals(24, stein.copper());
        assertTrue(stein.various());
        assertTrue(c.acquisitions().entrySet().stream().noneMatch(e -> e.getValue().stream().anyMatch(a ->
                "OTHER".equals(a.kind()) && a.icon() == null && a.note() == null && a.name().equals(c.items().get(e.getKey()).name()))));
        assertEquals(CatalogVendors.offers(c).size(), CatalogVendors.offers(c).keySet().stream().distinct().count());
    }
}
