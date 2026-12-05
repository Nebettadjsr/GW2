package craft;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static craft.CraftTestFixtures.ingredient;
import static craft.CraftTestFixtures.profile;
import static craft.CraftTestFixtures.quote;
import static craft.CraftTestFixtures.recipe;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** STORY-APP-020 / DOMAIN_SPEC.md section 22: owned stock candidate (a) leaves unused is listed to be sold. */
class SellFromStockTest {
    private static final int OUT = 100;
    private static final int MID = 200;
    private static final int RAW = 300;
    private static final int OTHER = 400;
    private static final CraftingSettings EXPERT =
            new CraftingSettings(true, true, 100_000, false, false, false).withExpertMode(true);

    private static final List<CharacterCraftingProfile> ROSTER = List.of(profile("Aria", "Artificer", 500));
    private static final Recipe ROOT = recipe(1, OUT, List.of(ingredient(MID, 1)));
    private static final Recipe MID_RECIPE = recipe(2, MID, 1, List.of(ingredient(RAW, 5)));
    private static final Map<Integer, PriceQuote> TP = Map.of(
            OUT, quote(1000, 1000), MID, quote(60, 60), RAW, quote(50, 50), OTHER, quote(10, 10));

    private static StockSale sell(CraftingSettings settings, Map<Integer, Integer> sellable,
                                  Map<Integer, Integer> accountBound, int crafts, Map<Integer, PriceQuote> tp) {
        return new SingleCraftExplainer().sellFromStock(ROOT, List.of(ROOT, MID_RECIPE), sellable, accountBound,
                Map.of(), ROSTER, tp, settings, Set.of(1, 2), crafts);
    }

    @Test
    void listsOwnedRawMaterialsLeftUnusedWhenTheIntermediateIsBought() {
        // (b) crafts one MID from the 5 owned RAW; (a) buys MID at 60 instead of spending 212 of owned stock.
        StockSale sale = sell(EXPERT, Map.of(RAW, 5), Map.of(), 5, TP);
        assertEquals(List.of(new StockSale.Item(RAW, 5, 212)), sale.items(), "5 x 50 less the 15% fee (250 - 38)");
        assertEquals(212, sale.totalCopper());
    }

    @Test
    void sortsByValueDescendingAndSkipsUnpricedItems() {
        Recipe mid = recipe(2, MID, 1, List.of(ingredient(RAW, 5), ingredient(OTHER, 5)));
        Recipe root = ROOT;
        StockSale sale = new SingleCraftExplainer().sellFromStock(root, List.of(root, mid),
                Map.of(RAW, 5, OTHER, 5), Map.of(), Map.of(), ROSTER, TP, EXPERT, Set.of(1, 2), 5);
        assertEquals(List.of(RAW, OTHER), sale.items().stream().map(StockSale.Item::itemId).toList());
        for (int i = 1; i < sale.items().size(); i++) {
            assertTrue(sale.items().get(i - 1).valueCopper() >= sale.items().get(i).valueCopper());
        }
        assertEquals(sale.items().stream().mapToLong(StockSale.Item::valueCopper).sum(), sale.totalCopper());
        Map<Integer, PriceQuote> noRawPrice = Map.of(OUT, quote(1000, 1000), MID, quote(60, 60), OTHER, quote(10, 10));
        StockSale unpriced = new SingleCraftExplainer().sellFromStock(root, List.of(root, mid),
                Map.of(RAW, 5), Map.of(), Map.of(), ROSTER, noRawPrice, EXPERT, Set.of(1, 2), 5);
        assertTrue(unpriced.items().isEmpty(), "an item without a sell price cannot be sold");
    }

    @Test
    void valuesStockAtTheListingSellPriceWhenListingSellIsOn() {
        CraftingSettings listing = new CraftingSettings(true, true, 100_000, true, false, false).withExpertMode(true);
        Map<Integer, PriceQuote> tp = Map.of(OUT, quote(1000, 1000), MID, quote(60, 60), RAW, quote(40, 50));
        StockSale instant = sell(EXPERT, Map.of(RAW, 5), Map.of(), 5, tp);
        assertEquals(170, instant.totalCopper(), "instant sell = bid 40: 200 less the 15% fee");
        StockSale sale = sell(listing, Map.of(RAW, 5), Map.of(), 5, tp);
        assertEquals(List.of(new StockSale.Item(RAW, 5, 212)), sale.items(), "listing sell = ask 50: 250 less the fee");
    }

    @Test
    void isEmptyWithoutExpertMode() {
        assertTrue(sell(EXPERT.withExpertMode(false), Map.of(RAW, 5), Map.of(), 5, TP).items().isEmpty());
    }

    @Test
    void isEmptyWhenOwnedFirstWins() {
        // MID costs 400 to buy: crafting it from the owned RAW (212) is cheaper, so (b) wins.
        Map<Integer, PriceQuote> dear = Map.of(OUT, quote(1000, 1000), MID, quote(400, 400), RAW, quote(50, 50));
        assertTrue(sell(EXPERT, Map.of(RAW, 5), Map.of(), 1, dear).items().isEmpty());
    }

    @Test
    void boundMaterialsNeverAppear() {
        assertTrue(sell(EXPERT, Map.of(), Map.of(RAW, 5), 5, TP).items().isEmpty());
    }

    @Test
    void zeroCraftsGiveAnEmptyList() {
        assertTrue(sell(EXPERT, Map.of(RAW, 5), Map.of(), 0, TP).items().isEmpty());
    }
}
