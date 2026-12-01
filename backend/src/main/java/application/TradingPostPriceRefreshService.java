package application;

import sync.TradingPostPriceRefreshGateway;

/**
 * Application-layer use case for Trading Post price refresh. Owns the two distinctly scoped
 * price-refresh variants - the discovery-relevant item set and the profit-relevant item set - via
 * {@link TradingPostPriceRefreshGateway}; item relevance selection, quote fetching and persistence all remain exactly as implemented by
 * {@code sync.TpSync}/its relevance collectors. Performs no calculation itself.
 */
public class TradingPostPriceRefreshService {

    private final TradingPostPriceRefreshGateway gateway;

    public TradingPostPriceRefreshService() {
        this(new TradingPostPriceRefreshGateway());
    }

    /** Seam used by application-layer tests to substitute a fake gateway. */
    public TradingPostPriceRefreshService(TradingPostPriceRefreshGateway gateway) {
        this.gateway = gateway;
    }

    public synchronized void refreshForDiscovery() throws Exception {
        gateway.syncTpPricesForDiscovery();
    }

    public synchronized void refreshForProfit() throws Exception {
        gateway.syncTpPricesForProfit();
    }

    /** Required-ID refresh for one account's calculation; same shared cache and exclusion as the global one. */
    public synchronized void refreshForDiscovery(model.AccountScope scope) throws Exception {
        gateway.syncTpPricesForDiscovery(scope);
    }

    public synchronized void refreshForProfit(model.AccountScope scope) throws Exception {
        gateway.syncTpPricesForProfit(scope);
    }

    /** Explicit-id quote refresh (selected Forge project / catalogue outputs); same shared exclusion and policy. */
    public synchronized void refreshForIds(java.util.Set<Integer> itemIds) throws Exception {
        gateway.syncTpPricesForIds(itemIds);
    }

    /** As {@link #refreshForProfit(model.AccountScope)}, plus the enabled Mystic Forge catalog's item ids. */
    public synchronized void refreshForProfit(model.AccountScope scope, boolean allowForge) throws Exception {
        if (allowForge) gateway.syncTpPricesForProfit(scope, true);
        else gateway.syncTpPricesForProfit(scope);
    }

    /** Order-book refresh for the given ids (only missing or older than ten minutes are fetched); same shared exclusion. */
    public synchronized void refreshOrderBooks(java.util.Collection<Integer> itemIds) throws Exception {
        gateway.syncOrderBooks(itemIds);
    }
}
