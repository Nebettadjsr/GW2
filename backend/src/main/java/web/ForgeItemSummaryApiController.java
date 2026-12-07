package web;

import application.ForgeCatalogItems;
import craft.MysticForgeCatalog;
import craft.PriceQuote;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import parser.MysticForgeCatalogLoader;
import repo.ItemSummaryRepository;
import repo.tp.TpPriceRepository;

import java.util.Set;
import java.util.function.Supplier;

/** Public header read: item facts come from the Mystic Forge catalogue, prices from the cached quotes; no live item call. */
@RestController
@RequestMapping("/api/mystic-forge/items")
public final class ForgeItemSummaryApiController {
    private final Supplier<MysticForgeCatalog> catalog;
    private final TpPriceRepository prices;

    public ForgeItemSummaryApiController() { this(MysticForgeCatalogLoader::bundled, new TpPriceRepository()); }

    ForgeItemSummaryApiController(Supplier<MysticForgeCatalog> catalog, TpPriceRepository prices) {
        this.catalog = catalog;
        this.prices = prices;
    }

    public record SummaryResponse(ItemSummaryRepository.Summary item, Integer instantBuyCopper,
                                  Integer instantSellCopper, boolean completing) { }

    @GetMapping(path = "/{itemId}/summary", produces = MediaType.APPLICATION_JSON_VALUE)
    public SummaryResponse summary(@PathVariable("itemId") int itemId) throws Exception {
        if (itemId <= 0 || (catalog.get().recipes().stream().noneMatch(r -> r.outputItemId == itemId)
                && craft.ForgeReferenceRecipes.all().stream().noneMatch(r -> r.outputItemId() == itemId))) {
            throw new ApiValidationException("itemId must identify a Mystic Forge output");
        }
        var known = ForgeCatalogItems.infos(catalog.get(), Set.of(itemId)).get(itemId);
        var item = new ItemSummaryRepository.Summary(known == null ? null : known.type, known == null ? null : known.subtype,
                known == null ? null : known.rarity, null, null, null, null, null,
                known == null ? null : known.weightClass, null, null, true);
        PriceQuote quote = prices.loadCurrentTradeableQuotes(Set.of(itemId)).get(itemId);
        return new SummaryResponse(item, quote == null || quote.sellUnit == null || quote.sellUnit <= 0 ? null : quote.sellUnit,
                quote == null || quote.buyUnit == null || quote.buyUnit <= 0 ? null : quote.buyUnit, false);
    }
}
