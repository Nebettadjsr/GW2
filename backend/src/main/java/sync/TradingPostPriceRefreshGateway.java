package sync;

/**
 * Thin instantiable seam over the static {@link TpSync} price-refresh calls,
 * mirroring {@link AccountRefreshGateway}/{@link GlobalDataRefreshGateway}'s precedent:
 * {@code TpSync} is a non-instantiable utility class with no overridable methods, so this
 * gateway exists purely to give {@code application.TradingPostPriceRefreshService} a
 * replaceable collaborator: a fake subclass substitutes for it in application-layer tests
 * without any live GW2 API or database access.
 */
public class TradingPostPriceRefreshGateway {

    public void syncTpPricesForDiscovery() throws Exception {
        TpSync.syncTpPricesForDiscovery();
    }

    public void syncTpPricesForProfit() throws Exception {
        TpSync.syncTpPricesForProfit();
    }

    public void syncTpPricesForDiscovery(model.AccountScope scope) throws Exception {
        TpSync.syncTpPricesForDiscovery(scope);
    }

    public void syncTpPricesForProfit(model.AccountScope scope) throws Exception {
        TpSync.syncTpPricesForProfit(scope);
    }

    public void syncTpPricesForIds(java.util.Set<Integer> itemIds) throws Exception {
        TpSync.syncTpPricesForIds(itemIds);
    }

    public void syncTpPricesForProfit(model.AccountScope scope, boolean allowForge) throws Exception {
        if (allowForge) TpSync.syncTpPricesForProfit(scope, parser.MysticForgeCatalogLoader.bundled().itemIds());
        else TpSync.syncTpPricesForProfit(scope);
    }

    public void syncOrderBooks(java.util.Collection<Integer> itemIds) throws Exception {
        OrderBookSync.syncOrderBooks(itemIds);
    }
}
