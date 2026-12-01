package application;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

/**
 * Coordination for the shared Trading Post quote refresh a calculation needs, kept deliberately
 * separate from {@link ScopedAccountRefreshCoordinator}: the two mechanisms have different scopes,
 * different caching policies and different operation keys, and must stay distinguishable.
 *
 * <p>No feature-specific cache or fetch path is introduced. The required item set, the ten-minute
 * reuse policy and the batched upstream fetch all remain where they already are, behind
 * {@link TradingPostPriceRefreshService} and the collectors it delegates to, which Profit and
 * Discovery continue to share.
 *
 * <p>What this adds is demand coordination:
 *
 * <ul>
 *   <li><b>Coalescing.</b> Concurrent callers reporting a coverage gap join one run instead of
 *       starting competing fetches of overlapping item sets.</li>
 *   <li><b>Rechecking.</b> A gap reported while a run is in flight makes that run take one further
 *       pass when it finishes. Because the required set is recomputed from the database at the start
 *       of each pass, that pass covers exactly the ids still missing or stale — including ids that
 *       became relevant only because an account refresh changed recipe knowledge meanwhile.</li>
 *   <li><b>One entry path.</b> Every demand for shared quotes - the cached Profit calculation, the
 *       manual {@code POST /api/prices/refresh} for either {@link Variant}, and any later caller -
 *       is admitted here. Each variant has its own task key (as before) and its own coalescing
 *       state, while the upstream work of both goes through the one shared
 *       {@link TradingPostPriceRefreshService} instance, whose methods exclude each other. A run
 *       that waits behind the other variant therefore recomputes its required ids from the shared
 *       {@code tp_prices} quotes afterwards and fetches only what is still missing or older than
 *       ten minutes: overlapping ids are fetched once, and ids that only the second feature needs
 *       are still covered.</li>
 *   <li><b>Bounded work.</b> One further pass per reported gap, never a self-feeding loop: an item
 *       the upstream API never answers for stays uncovered and keeps the result provisional rather
 *       than being refetched forever or declared authoritatively unavailable.</li>
 * </ul>
 */
public class TradingPostRefreshCoordinator {

    /** The two requestable item sets; each keeps the task key it has always been reported under. */
    public enum Variant {
        PROFIT("PRICE_REFRESH_PROFIT"),
        DISCOVERY("PRICE_REFRESH_DISCOVERY");

        private final String operation;

        Variant(String operation) {
            this.operation = operation;
        }

        public String operation() {
            return operation;
        }
    }

    /** The pre-existing operation key for the Profit item set (see {@code web.PriceRefreshVariant}). */
    public static final String PROFIT_OPERATION = Variant.PROFIT.operation();

    public static final String REUSE_ADMITTED = "ADMITTED";

    /** A run is already in flight and will take one more pass for this demand when it ends. */
    public static final String REUSE_COALESCED_INTO_ACTIVE_RUN = "COALESCED_INTO_ACTIVE_RUN";

    /** Another entry point holds the operation key; the demand is kept and nothing was adopted. */
    public static final String REUSE_WAITING_FOR_UNRELATED_TASK = "WAITING_FOR_UNRELATED_TASK";

    /** Coordination state of one variant; guarded by the coordinator's monitor. */
    private static final class State {
        boolean demanded;
        /** Explicit global/manual demand, tracked apart from scoped demand so neither hides the other. */
        boolean globalDemanded;
        /** Accounts whose required item sets were demanded; empty means the global selection. */
        final java.util.Set<model.AccountScope> scopes = new java.util.LinkedHashSet<>();
        /** The subset of {@link #scopes} whose calculation enabled Mystic Forge (their demand is a superset). */
        final java.util.Set<model.AccountScope> forgeScopes = new java.util.LinkedHashSet<>();
        /** Explicit positive item ids demanded by selected Forge projects/catalogue; coalesced into one pass. */
        final java.util.Set<Integer> explicitIds = new java.util.TreeSet<>();
        boolean draining;
        String activeTaskId;
        int completedPasses;
        CalculationFreshness.RefreshFailure lastFailure;
    }

    private final TradingPostPriceRefreshService refresh;
    private final BackgroundTasks tasks;
    private final Map<Variant, State> states = new EnumMap<>(Variant.class);

    public TradingPostRefreshCoordinator(TradingPostPriceRefreshService refresh, BackgroundTasks tasks) {
        this.refresh = refresh;
        this.tasks = tasks;
        for (Variant variant : Variant.values()) states.put(variant, new State());
    }

    /** @param taskId the task to poll, null when none could be admitted or identified */
    public record Admission(String taskId, String reuse) {
    }

    /**
     * Records that {@code variant}'s item set is not fully covered and makes sure a run is working
     * on it. A demand raised while that variant's run is in flight earns exactly one recheck pass.
     */
    public synchronized Admission require(Variant variant) {
        return require(variant, null);
    }

    /** Profit coverage for one authorized account's required item set (STORY-API-011). */
    public Admission requireProfitCoverage(model.AccountScope scope) {
        return require(Variant.PROFIT, scope);
    }

    /** As {@link #requireProfitCoverage(model.AccountScope)}; {@code allowForge} adds the Forge catalog's items. */
    public synchronized Admission requireProfitCoverage(model.AccountScope scope, boolean allowForge) {
        if (allowForge && scope != null) states.get(Variant.PROFIT).forgeScopes.add(scope);
        return require(Variant.PROFIT, scope);
    }

    /**
     * Demands quotes for exactly {@code itemIds} (positive ids only) on the shared PROFIT run: the same single-flight
     * task, coalescing and ten-minute batching as every other demand. An empty set admits nothing.
     */
    public synchronized Admission requireItems(java.util.Collection<Integer> itemIds, model.AccountScope scope) {
        java.util.Set<Integer> positive = new java.util.TreeSet<>();
        for (Integer id : itemIds) if (id != null && id > 0) positive.add(id);
        if (positive.isEmpty()) return new Admission(null, REUSE_ADMITTED);
        states.get(Variant.PROFIT).explicitIds.addAll(positive);
        return require(Variant.PROFIT, null, true);
    }

    /** Task key of the order-book refresh (REQ-OB-7); distinct from both quote variants. */
    public static final String ORDER_BOOK_OPERATION = "ORDER_BOOK_REFRESH";

    private final java.util.Set<Integer> orderBookIds = new java.util.TreeSet<>();
    private boolean orderBookDraining;
    private String orderBookTaskId;
    private int orderBookPasses;
    private CalculationFreshness.RefreshFailure orderBookFailure;
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(TradingPostRefreshCoordinator.class);

    /**
     * Demands order books for exactly {@code itemIds} (positive ids only) and returns without waiting for the
     * GW2 API. Concurrent demands accumulate into the one in-flight run, which takes a further pass for ids
     * added meanwhile; each pass fetches only ids still missing or older than ten minutes, so an id demanded
     * twice is not fetched twice. An empty set admits nothing.
     */
    public synchronized Admission requireOrderBooks(java.util.Collection<Integer> itemIds) {
        boolean any = false;
        for (Integer id : itemIds) {
            if (id != null && id > 0) {
                orderBookIds.add(id);
                any = true;
            }
        }
        if (!any) return new Admission(null, REUSE_ADMITTED);
        if (orderBookDraining) return new Admission(orderBookTaskId, REUSE_COALESCED_INTO_ACTIVE_RUN);
        orderBookDraining = true;
        try {
            orderBookTaskId = tasks.submit(ORDER_BOOK_OPERATION, this::drainOrderBooks);
            return new Admission(orderBookTaskId, REUSE_ADMITTED);
        } catch (BackgroundTasks.OperationAlreadyRunning foreign) {
            orderBookDraining = false;
            orderBookTaskId = foreign.existingTaskId();
            return new Admission(foreign.existingTaskId(), REUSE_WAITING_FOR_UNRELATED_TASK);
        } catch (RuntimeException admissionFailure) {
            orderBookDraining = false;
            throw admissionFailure;
        }
    }

    private void drainOrderBooks() throws Exception {
        boolean released = false;
        try {
            while (true) {
                java.util.Set<Integer> pass;
                synchronized (this) {
                    if (orderBookIds.isEmpty()) {
                        // Empty check and release are one step under the monitor: a demand admitted as
                        // coalesced is either seen here or finds no active run and starts a new one.
                        orderBookDraining = false;
                        orderBookTaskId = null;
                        released = true;
                        return;
                    }
                    pass = new java.util.TreeSet<>(orderBookIds);
                    orderBookIds.clear();
                }
                try {
                    refresh.refreshOrderBooks(pass);
                    synchronized (this) {
                        orderBookPasses++;
                        orderBookFailure = null;
                    }
                } catch (Exception failure) {
                    LOG.warn("Order-book refresh pass failed: {}: {}", failure.getClass().getName(), failure.getMessage());
                    synchronized (this) {
                        orderBookFailure = new CalculationFreshness.RefreshFailure(
                                CalculationFreshness.RefreshKind.TRADING_POST, orderBookTaskId,
                                "ORDER_BOOK_REFRESH_FAILED",
                                "Order book refresh failed; the previously fetched order books are unchanged",
                                true);
                    }
                    throw failure;
                }
            }
        } finally {
            if (!released) {
                synchronized (this) {
                    orderBookDraining = false;
                    orderBookTaskId = null;
                }
            }
        }
    }

    public synchronized int completedOrderBookPasses() {
        return orderBookPasses;
    }

    public synchronized boolean refreshingOrderBooks() {
        return orderBookDraining;
    }

    public synchronized Optional<CalculationFreshness.RefreshFailure> lastOrderBookFailure() {
        return Optional.ofNullable(orderBookFailure);
    }

    private Admission require(Variant variant, model.AccountScope scope, boolean explicitOnly) {
        State state = states.get(variant);
        state.demanded = true;
        if (state.draining) return new Admission(state.activeTaskId, REUSE_COALESCED_INTO_ACTIVE_RUN);
        state.draining = true;
        try {
            state.activeTaskId = tasks.submit(variant.operation(), () -> drain(variant, state));
            return new Admission(state.activeTaskId, REUSE_ADMITTED);
        } catch (BackgroundTasks.OperationAlreadyRunning foreign) {
            state.draining = false;
            state.activeTaskId = foreign.existingTaskId();
            return new Admission(foreign.existingTaskId(), REUSE_WAITING_FOR_UNRELATED_TASK);
        } catch (RuntimeException admissionFailure) {
            state.draining = false;
            throw admissionFailure;
        }
    }

    /**
     * As {@link #require(Variant)}, but the run's required ids are those of {@code scope}'s
     * calculation instead of the no-account global selection. The task, the exclusion key, the
     * coalescing and the shared quote cache stay one per variant: demands from several accounts
     * accumulate into the same run, which fetches each account's still-stale ids once.
     */
    public synchronized Admission require(Variant variant, model.AccountScope scope) {
        State state = states.get(variant);
        state.demanded = true;
        if (scope != null) state.scopes.add(scope);
        else state.globalDemanded = true;
        if (state.draining) {
            return new Admission(state.activeTaskId, REUSE_COALESCED_INTO_ACTIVE_RUN);
        }

        // Submitted under this monitor for the same reason as the account coordinator's.
        state.draining = true;
        try {
            state.activeTaskId = tasks.submit(variant.operation(), () -> drain(variant, state));
            return new Admission(state.activeTaskId, REUSE_ADMITTED);

        } catch (BackgroundTasks.OperationAlreadyRunning foreign) {
            state.draining = false;
            state.activeTaskId = foreign.existingTaskId();
            return new Admission(foreign.existingTaskId(), REUSE_WAITING_FOR_UNRELATED_TASK);

        } catch (RuntimeException admissionFailure) {
            state.draining = false;
            throw admissionFailure;
        }
    }

    /**
     * Brings the variant's quotes up to date before a calculation reads them, on the caller's
     * thread, and returns only when that has completed (or throws the failure unchanged). This is
     * the entry for calculations that must keep their synchronous result/error contract: they may
     * not be answered from missing or stale quotes, so the demand cannot merely be scheduled.
     *
     * <p>It still goes through the one coordinator: the upstream work is the shared service's,
     * whose methods exclude every other run (manual, scheduled-by-demand or another calculation),
     * so a call arriving behind another run recomputes its required ids afterwards and fetches only
     * what is still missing or older than ten minutes. A manual run of the same variant that is in
     * flight is told to take one recheck pass, so ids this demand adds are covered there too.
     */
    public void refreshAndAwait(Variant variant) throws Exception {
        refreshAndAwait(variant, null);
    }

    /** The same synchronous refresh limited to {@code scope}'s required ids (null = global selection). */
    public void refreshAndAwait(Variant variant, model.AccountScope scope) throws Exception {
        refreshAndAwait(variant, scope, false);
    }

    /** As {@link #refreshAndAwait(Variant, model.AccountScope)}, with the Forge catalog's items when enabled. */
    public void refreshAndAwait(Variant variant, model.AccountScope scope, boolean forgeNow) throws Exception {
        State state = states.get(variant);
        synchronized (this) {
            if (state.draining) {
                state.demanded = true;
                if (scope != null) state.scopes.add(scope);
                else state.globalDemanded = true;
                if (scope != null && forgeNow) state.forgeScopes.add(scope);
            }
        }
        try {
            refreshFor(variant, scope, forgeNow);
        } catch (Exception failure) {
            synchronized (this) {
                state.lastFailure = new CalculationFreshness.RefreshFailure(
                        CalculationFreshness.RefreshKind.TRADING_POST, null,
                        "PRICE_REFRESH_FAILED",
                        "Trading Post price refresh failed; the previously fetched quotes are unchanged",
                        true);
            }
            throw failure;
        }
        synchronized (this) {
            state.completedPasses++;
            state.lastFailure = null;
        }
    }

    private void refreshFor(Variant variant, model.AccountScope scope) throws Exception {
        refreshFor(variant, scope, false);
    }

    private void refreshFor(Variant variant, model.AccountScope scope, boolean forge) throws Exception {
        switch (variant) {
            case PROFIT -> {
                if (scope == null) refresh.refreshForProfit();
                else if (forge) refresh.refreshForProfit(scope, true);
                else refresh.refreshForProfit(scope);
            }
            case DISCOVERY -> { if (scope == null) refresh.refreshForDiscovery(); else refresh.refreshForDiscovery(scope); }
        }
    }

    private void drain(Variant variant, State state) throws Exception {
        try {
            while (true) {
                java.util.List<model.AccountScope> pass;
                java.util.Set<model.AccountScope> forgePass;
                boolean global;
                java.util.Set<Integer> explicit;
                synchronized (this) {
                    if (!state.demanded) return;
                    state.demanded = false;
                    explicit = new java.util.TreeSet<>(state.explicitIds);
                    state.explicitIds.clear();
                    global = state.globalDemanded || (state.scopes.isEmpty() && explicit.isEmpty());
                    state.globalDemanded = false;
                    pass = new java.util.ArrayList<>(state.scopes);
                    state.scopes.clear();
                    forgePass = new java.util.HashSet<>(state.forgeScopes);
                    state.forgeScopes.clear();
                }

                try {
                    if (global) refreshFor(variant, null);
                    if (!explicit.isEmpty()) refresh.refreshForIds(explicit);
                    for (model.AccountScope scope : pass) refreshFor(variant, scope, forgePass.contains(scope));
                    synchronized (this) {
                        state.completedPasses++;
                        state.lastFailure = null;
                    }
                } catch (Exception failure) {
                    synchronized (this) {
                        state.lastFailure = new CalculationFreshness.RefreshFailure(
                                CalculationFreshness.RefreshKind.TRADING_POST, state.activeTaskId,
                                "PRICE_REFRESH_FAILED",
                                "Trading Post price refresh failed; the previously fetched quotes are unchanged",
                                true);
                    }
                    throw failure;
                }
            }
        } finally {
            synchronized (this) {
                state.draining = false;
                state.activeTaskId = null;
            }
        }
    }

    /** How many Profit fetch passes have completed successfully; the coalescing assertion reads this. */
    public synchronized int completedPasses() {
        return completedPasses(Variant.PROFIT);
    }

    public synchronized int completedPasses(Variant variant) {
        return states.get(variant).completedPasses;
    }

    public synchronized boolean refreshing() {
        return states.get(Variant.PROFIT).draining;
    }

    public synchronized boolean refreshing(Variant variant) {
        return states.get(variant).draining;
    }

    public synchronized Optional<CalculationFreshness.RefreshFailure> lastFailure() {
        return lastFailure(Variant.PROFIT);
    }

    public synchronized Optional<CalculationFreshness.RefreshFailure> lastFailure(Variant variant) {
        return Optional.ofNullable(states.get(variant).lastFailure);
    }
}
