package application;

import craft.CraftingSettings;
import model.AccountScope;
import repo.AccountSourceStateRepository;
import repo.DiscChoice;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * Crafting Profit's stale-while-revalidate use case.
 *
 * <p>It replaces the two blocking paths the feature used to take — the account freshness gate that
 * refused the request with 503 while a refresh ran, and the synchronous Trading Post fetch inside
 * the request — with one ordering:
 *
 * <ol>
 *   <li><b>Capture.</b> Open one snapshot session and read the required account sources' completion
 *       markers and the required item set's quote coverage from it.</li>
 *   <li><b>Calculate.</b> If those captured inputs can produce a result, run the ordinary backend
 *       calculation on the same session, so every input comes from one published generation. Expired
 *       inputs are calculated from; a never-synchronized source is not invented.</li>
 *   <li><b>Coordinate.</b> Only then admit the refresh work the capture showed to be needed, and
 *       describe the captured inputs in the freshness envelope. Nothing in this step can change what
 *       was calculated or advance a completion marker, and nothing waits for upstream work.</li>
 * </ol>
 *
 * <p>Admitting after calculating is deliberate: the envelope must describe the inputs the result
 * came from rather than newer markers, and the account writer then never runs while this request's
 * read snapshot is open.
 *
 * <p>Every call is account-scoped; there is no unscoped calculation path.
 *
 * <p>The domain is untouched by all of this. It still receives ordinary calculation inputs and has
 * no clock, task handle or freshness metadata; profit mathematics, inventory ownership, fees and
 * quantities are exactly those of {@link CraftingProfitService}.
 */
public class CachedCraftingProfitService {

    /** Default account TTL, matching the configured HTTP freshness policy. */
    public static final Duration DEFAULT_ACCOUNT_MAX_AGE = Duration.ofMinutes(15);

    /** A cached read that needs a refresh but carries no GW2 key: reported, never admitted (STORY-API-011). */
    public static final String CREDENTIAL_REQUIRED = "CREDENTIAL_REQUIRED";

    /** The detail explains the same input generation the caller's row was computed from. */
    public static final String CONSISTENCY_FRESH_CALCULATION = "FRESH_CALCULATION";

    /**
     * The inputs changed since the caller's row: this response is a complete recalculation, and its
     * own {@code row} — not the caller's older one — is what its tree explains.
     */
    public static final String CONSISTENCY_RECALCULATED_FOR_CHANGED_INPUTS =
            "RECALCULATED_FOR_CHANGED_INPUTS";

    private final ProfitInputSession.Factory sessions;
    private final Function<ProfitInputSession, CraftingProfitService> profitServices;
    private final CalculationInputVersions.AccountSourceStateReader accountSourceStates;
    private final CalculationInputVersions.PriceCoverageReader priceCoverage;
    private final TradingPostRefreshCoordinator priceRefresh;
    private final BackgroundTasks tasks;
    private final Clock clock;
    private final Duration accountMaxAge;
    private final ProfitResultCache<CachedProfit> results;
    /** Planning stage of provisional answers, so the follow-up after order books arrive only prices depth. */
    private final ProfitResultCache<CraftingProfitService.Planned> plans;
    /** Profit signs of the paths of one Forge tile; separate from {@code results} and {@code plans}. */
    private final ProfitResultCache<Map<Integer, Boolean>> pathMargins;
    private ScopedAccountRefreshCoordinator scopedRefresh;
    private CharacterRoster roster;

    /** The names of the characters one account owns, read without recording activity. */
    @FunctionalInterface
    public interface CharacterRoster {
        /**
         * The names on the account's published roster (possibly empty: a published empty roster), or
         * {@link Optional#empty()} when the CHARACTERS source was never published for the scope.
         */
        Optional<List<String>> namesOf(AccountScope scope) throws DataStoreException;
    }

    /** The selected character is not on the authorized account's roster; nothing was calculated. */
    public static final class CharacterNotOwnedException extends RuntimeException {
        public CharacterNotOwnedException() {
            super("selected character is not on the authorized account");
        }
    }

    /** Binds the roster lookup a character-scoped request is validated against before any work. */
    public CachedCraftingProfitService withCharacterRoster(CharacterRoster roster) {
        this.roster = roster;
        return this;
    }

    /**
     * A selected character must be on the account's published roster before activity, capture or
     * calculation. A published roster rejects every name not on it, including any name when the
     * published roster is empty. An account whose roster was never published has nothing to compare
     * with; that stays the pending (no-result) case rather than a rejection.
     */
    private void verifyCharacter(AccountScope scope, DiscChoice choice) throws DataStoreException {
        if (roster == null || choice == null || choice.kind != DiscChoice.Kind.CHAR_DISCIPLINE) return;
        Optional<List<String>> owned = roster.namesOf(scope);
        if (owned.isPresent() && !owned.get().contains(choice.charName)) throw new CharacterNotOwnedException();
    }

    /**
     * Binds the credential-aware coordinator keyed requests admit through (STORY-API-011). Without
     * it, a request that carries a key is treated exactly like one that carries none.
     */
    public CachedCraftingProfitService withScopedRefresh(ScopedAccountRefreshCoordinator coordinator) {
        this.scopedRefresh = coordinator;
        return this;
    }

    /**
     * The caller's transient proof for a keyed calculation: the trusted context, the presented
     * session and the key. Never stored; handed only to {@link ScopedAccountRefreshCoordinator}.
     */
    public record KeyedAdmission(application.access.AccountContext context, String sessionId, String apiKey,
                                 java.util.concurrent.atomic.AtomicReference<application.access.AccountAccessService.KeyedProof> proof) {
        /** {@code proof} is request-local: filled by the preflight, reused by admission of the same request. */
        public KeyedAdmission(application.access.AccountContext context, String sessionId, String apiKey) {
            this(context, sessionId, apiKey, new java.util.concurrent.atomic.AtomicReference<>());
        }

        @Override public String toString() { return "KeyedAdmission[context=" + context + ", apiKey=<redacted>]"; }
    }

    /**
     * The use case over one account-scoped snapshot per call: the account's markers are captured
     * through {@code accountSourceStates} and the shared quote coverage through {@code priceCoverage}.
     */
    public CachedCraftingProfitService(ProfitInputSession.Factory sessions,
                                       Function<ProfitInputSession, CraftingProfitService> profitServices,
                                       CalculationInputVersions.AccountSourceStateReader accountSourceStates,
                                       CalculationInputVersions.PriceCoverageReader priceCoverage,
                                       TradingPostRefreshCoordinator priceRefresh,
                                       BackgroundTasks tasks,
                                       Clock clock,
                                       Duration accountMaxAge) {
        this.sessions = sessions;
        this.profitServices = profitServices;
        this.accountSourceStates = accountSourceStates;
        this.priceCoverage = priceCoverage;
        this.priceRefresh = priceRefresh;
        this.tasks = tasks;
        this.clock = clock;
        this.accountMaxAge = accountMaxAge;
        this.results = new ProfitResultCache<>(clock);
        this.plans = new ProfitResultCache<>(clock, ProfitResultCache.MAX_TTL, 1, 50);
        this.pathMargins = new ProfitResultCache<>(clock);
    }

    /**
     * One table calculation and the freshness of what it used.
     *
     * @param data null when no usable cached inputs existed; never a fabricated empty result
     */
    public record ProfitOutcome(CraftingProfitService.ProfitData data, CalculationFreshness freshness,
                                Timings timings) {

        public ProfitOutcome(CraftingProfitService.ProfitData data, CalculationFreshness freshness) {
            this(data, freshness, Timings.NONE);
        }

        public boolean hasResult() {
            return data != null;
        }
    }

    /**
     * Where a profit request spent its time (monotonic clock, nanoseconds), for Server-Timing and the
     * request log. {@code cache} is {@code hit}, {@code miss} or {@code wait}; {@code none} when the
     * request had no usable inputs. Carries no account or item data.
     */
    public record Timings(long loadNanos, long planNanos, long depthNanos, int depthEligible, String cache,
                          long candidatesEvaluated, long candidateBWon, craft.PlanCapture.SimCounts sims) {
        public static final Timings NONE = new Timings(0, 0, 0, 0, "none", 0, 0, craft.PlanCapture.SimCounts.NONE);
    }

    /**
     * One recipe's resolution detail, the row it explains, and the freshness of what both used.
     *
     * @param detail null when no usable cached inputs existed
     */
    public record ResolutionOutcome(CraftingResolutionDetail detail,
                                    String consistency,
                                    CalculationFreshness freshness) {

        public boolean hasResult() {
            return detail != null;
        }
    }

    /**
     * One account's table calculation (STORY-APP-015).
     *
     * <p>Three steps in the same order, with the account carried through all of them: the
     * capture reads that account's markers and the calculation reads that account's rows, both from
     * the one snapshot {@code sessions.open(scope)} pinned, and the freshness envelope reports the
     * generations that capture actually saw rather than whatever has been published since.
     */
    public ProfitOutcome profit(AccountScope scope, DiscChoice choice, CraftingSettings settings) throws Exception {
        return profit(scope, choice, settings, null);
    }

    public ProfitOutcome profit(AccountScope scope, DiscChoice choice, CraftingSettings settings,
                                KeyedAdmission keyed) throws Exception {
        return profit(scope, choice, settings, keyed, keyed == null ? null : keyed.context());
    }

    /**
     * @param readContext the already validated request context, independent of optional keyed refresh
     *                    admission: it alone decides whether the cached wallet may be read (grant and endpoint).
     */
    public ProfitOutcome profit(AccountScope scope, DiscChoice choice, CraftingSettings settings,
                                KeyedAdmission keyed, application.access.AccountContext readContext) throws Exception {
        settings = CraftingSettings.ordinaryOnly(settings);
        String requestId = UUID.randomUUID().toString();
        CalculationInputVersions captured;
        CraftingProfitService.ProfitData data = null;
        ProfitResultCache.Claim<CachedProfit> claim = null;
        long start = System.nanoTime();
        long calcPlan = 0, calcDepth = 0;
        int eligible = 0;
        long candEvaluated = 0, candWon = 0;
        craft.PlanCapture.SimCounts sims = craft.PlanCapture.SimCounts.NONE;
        String cacheState = "none";

        verifyProof(keyed);
        verifyCharacter(scope, choice);
        boolean wallet = walletAuthorized(readContext, keyed);
        try (ProfitInputSession session = sessions.open(scope).authorizeWallet(wallet)) {
            captured = capture(session, scope, wallet, settings);
            if (captured.usable()) {
                boolean booksFailed = priceRefresh.lastOrderBookFailure().isPresent();
                ProfitResultCache.Key key = new ProfitResultCache.Key(scope.id().toString(),
                        fingerprint(captured, choice, settings, wallet, booksFailed));
                claim = results.claim(key);
                while (claim.hit() != null) {
                    // Only the calculated table is reused; freshness, evaluatedAt and the sources needing
                    // refresh are evaluated from this request's own capture at the current instant.
                    CalculationInputVersions current = withOrderBooks(session, captured, claim.hit().data()
                            .resultsByRecipeId().values().stream().map(r -> r.orderBook));
                    if (sameOrderBooks(claim.hit().captured(), current)) {
                        data = claim.hit().data();
                        captured = current;
                        break;
                    }
                    // A book was refreshed, added or went missing since the table was priced: recalculate.
                    results.discard(key);
                    claim = results.claim(key);
                }
                if (claim.hit() != null) {
                    cacheState = "hit";
                } else if (claim.leader()) {
                    cacheState = "miss";
                    ProfitResultCache.Claim<CraftingProfitService.Planned> planClaim = plans.claim(key);
                    CraftingProfitService.Planned planned = planClaim.hit();
                    try {
                        CraftingProfitService calc = profitServices.apply(session).withOrderBookRetrievalFailed(booksFailed);
                        if (planned != null) {
                            // Same inputs as a provisional answer just given: only the depth step is repeated.
                            data = calc.reloadDepth(planned, settings);
                        } else {
                            data = calc.reload(choice, settings);
                            planned = calc.lastPlanned();
                        }
                        CraftingProfitService.StageTimes st = calc.lastStageTimes();
                        calcPlan = st.planNanos();
                        calcDepth = st.depthNanos();
                        eligible = st.depthEligible();
                        candEvaluated = st.candidatesEvaluated();
                        candWon = st.candidateBWon();
                        sims = st.sims();
                        captured = withOrderBooks(session, captured, data.resultsByRecipeId().values().stream()
                                .map(r -> r.orderBook));
                    } catch (Throwable failure) {
                        if (planClaim.leader()) plans.fail(key, planClaim, failure);
                        results.fail(key, claim, failure);
                        throw failure;
                    }
                    boolean finalAnswer = cacheable(captured);
                    if (planClaim.leader()) plans.complete(key, planClaim, planned, !finalAnswer && planned != null);
                    else if (finalAnswer) plans.discard(key);
                    results.complete(key, claim, new CachedProfit(data, captured), finalAnswer);
                }
            }
        }
        if (claim != null && claim.hit() == null && !claim.leader()) {
            cacheState = "wait";
            // The session is closed: a waiter holds no connection while the identical calculation runs.
            CachedProfit shared = await(claim.flight());
            data = shared.data();
            captured = shared.captured();
        }

        // load = the rest of the service call: session open, capture, input loading and any wait.
        long load = Math.max(System.nanoTime() - start - calcPlan - calcDepth, 0);
        return new ProfitOutcome(data, describe(requestId, captured, data != null, scope, keyed),
                new Timings(load, calcPlan, calcDepth, eligible, cacheState, candEvaluated, candWon, sims));
    }

    /** A finished calculation and the captured inputs (with order-book coverage) it was made from. */
    private record CachedProfit(CraftingProfitService.ProfitData data, CalculationInputVersions captured) { }

    /** The books a cached table was priced with are still the stored, fresh ones. */
    private static boolean sameOrderBooks(CalculationInputVersions priced, CalculationInputVersions current) {
        var then = priced.orderBookCoverage();
        var now = current.orderBookCoverage();
        if (then == null || now == null) return then == now;
        return current.orderBooksCovered() && java.util.Objects.equals(then.quoteVersion(), now.quoteVersion())
                && then.requiredItems() == now.requiredItems();
    }

    /** Provisional answers (stale or missing inputs, uncovered books) are never stored. */
    private static boolean cacheable(CalculationInputVersions captured) {
        return captured.confirmedCurrent() && captured.coverage().covered() && captured.orderBooksCovered()
                && captured.sourcesNeedingRefresh().isEmpty();
    }

    private static <T> T await(java.util.concurrent.CompletableFuture<T> flight) throws Exception {
        try {
            return flight.get();
        } catch (java.util.concurrent.ExecutionException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof Exception e) throw e;
            if (cause instanceof Error e) throw e;
            throw failure;
        }
    }

    /**
     * Every input of a table calculation: the account generations and price snapshot (inside
     * {@code inputsId}), the wallet authority, the order-book failure state and the whole request
     * (scope, own materials, buying, Max buy, listing buy/sell, daily, protection and its quantities).
     */
    static String fingerprint(CalculationInputVersions captured, DiscChoice choice, CraftingSettings s,
                              boolean wallet, boolean booksFailed) {
        StringBuilder m = new StringBuilder();
        m.append(captured.inputsId()).append("|wallet=").append(wallet).append("|booksFailed=").append(booksFailed);
        m.append("|choice=").append(choice == null ? null
                : choice.kind + "/" + choice.discipline + "/" + choice.charName + "/" + choice.rating);
        m.append("|own=").append(s.useOwnMats).append("|buy=").append(s.allowBuying).append("|max=").append(s.maxBuyCopper)
                .append("|lsell=").append(s.listingSell).append("|lbuy=").append(s.listingBuy)
                .append("|daily=").append(s.allowDailyCrafts).append("|forge=").append(s.allowMysticForge).append("|expert=").append(s.expertMode)
                .append("|prot=").append(s.materialProtectionEnabled)
                .append("|ids=").append(new java.util.TreeSet<>(s.protectedItemIds))
                .append("|bankIds=").append(new java.util.TreeSet<>(s.protectedBankItemIds))
                .append("|matIds=").append(new java.util.TreeSet<>(s.protectedMaterialItemIds))
                .append("|bankQ=").append(new java.util.TreeMap<>(s.protectedBankQuantities))
                .append("|matQ=").append(new java.util.TreeMap<>(s.protectedMaterialQuantities))
                .append("|bankA=").append(s.protectedBankAllocations)
                .append("|charA=").append(s.protectedCharacterAllocations);
        m.append("|charQ=");
        new java.util.TreeMap<>(s.protectedCharacterQuantities)
                .forEach((c, q) -> m.append(c).append(new java.util.TreeMap<>(q)).append(';'));
        try {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(m.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(hash);
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /** Drops every cached table result of a deleted account (deletion cleanup). */
    public void forgetAccount(AccountScope scope) {
        results.invalidateAccount(scope.id().toString());
        plans.invalidateAccount(scope.id().toString());
        pathMargins.invalidateAccount(scope.id().toString());
    }

    /** One account's resolution detail (STORY-APP-015).
     *
     * <p>The consistency verdict is scoped by construction: the captured identity includes the
     * account, so a calculation id established for a different account can never read as
     * {@code FRESH_CALCULATION} here.
     */
    public ResolutionOutcome resolution(AccountScope scope,
                                        int recipeId,
                                        DiscChoice choice,
                                        CraftingSettings settings,
                                        String basedOnCalculationId) throws Exception {
        return resolution(scope, recipeId, choice, settings, basedOnCalculationId, null, null, null);
    }

    public ResolutionOutcome resolution(AccountScope scope,
                                        int recipeId,
                                        DiscChoice choice,
                                        CraftingSettings settings,
                                        String basedOnCalculationId,
                                        KeyedAdmission keyed) throws Exception {
        return resolution(scope, recipeId, choice, settings, basedOnCalculationId, null, keyed,
                keyed == null ? null : keyed.context());
    }

    public ResolutionOutcome resolution(AccountScope scope,
                                        int recipeId,
                                        DiscChoice choice,
                                        CraftingSettings settings,
                                        String basedOnCalculationId,
                                        KeyedAdmission keyed,
                                        application.access.AccountContext readContext) throws Exception {
        return resolution(scope, recipeId, choice, settings, basedOnCalculationId, null, keyed, readContext);
    }

    /**
     * As above, with the selected row's order-book version ({@code basedOnOrderBookVersion}, the
     * {@code orderBook.booksVersion} of the table row): the detail then reads {@code FRESH_CALCULATION} only when the
     * inputs match <em>and</em> the books this row needed are the ones the table row was priced from. Absent (an
     * older client), only the inputs are compared.
     */
    public ResolutionOutcome resolution(AccountScope scope,
                                        int recipeId,
                                        DiscChoice choice,
                                        CraftingSettings settings,
                                        String basedOnCalculationId,
                                        String basedOnOrderBookVersion,
                                        KeyedAdmission keyed,
                                        application.access.AccountContext readContext) throws Exception {
        settings = CraftingSettings.ordinaryOnly(settings);
        String requestId = UUID.randomUUID().toString();
        CalculationInputVersions captured;
        CraftingResolutionDetail detail = null;

        verifyProof(keyed);
        verifyCharacter(scope, choice);
        boolean wallet = walletAuthorized(readContext, keyed);
        try (ProfitInputSession session = sessions.open(scope).authorizeWallet(wallet)) {
            captured = capture(session, scope, wallet, settings);
            if (captured.usable()) {
                detail = profitServices.apply(session).withOrderBookRetrievalFailed(priceRefresh.lastOrderBookFailure().isPresent()).resolveDetail(recipeId, choice, settings);
                if (detail.row() != null) {
                    captured = withOrderBooks(session, captured, java.util.stream.Stream.of(detail.row().orderBook));
                }
            }
        }

        boolean booksMatch = basedOnOrderBookVersion == null || detail == null || detail.row() == null
                || detail.row().orderBook == null
                || basedOnOrderBookVersion.equals(detail.row().orderBook.booksVersion());
        String consistency = basedOnCalculationId == null
                || (CalculationInputVersions.inputsPart(basedOnCalculationId).equals(captured.inputsId()) && booksMatch)
                ? CONSISTENCY_FRESH_CALCULATION
                : CONSISTENCY_RECALCULATED_FOR_CHANGED_INPUTS;

        return new ResolutionOutcome(detail, consistency, describe(requestId, captured, detail != null, scope, keyed));
    }

    /** The profit sign of every path of one tile; {@code margins} is null when no usable cached inputs existed. */
    public record PathMarginsOutcome(Map<Integer, Boolean> margins, CalculationFreshness freshness) { }

    /**
     * The profit sign of each recipe of one Forge tile in one account snapshot: one capture and one load for all of
     * them, the recipes planned in turn on the calling thread. {@code sign} turns a planned project into its sign (null =
     * unknown). The settings must not value or use own stock. The result is cached per account, tile, target, settings
     * and captured inputs, in its own cache.
     */
    public PathMarginsOutcome pathMargins(AccountScope scope, String tileKey, java.util.List<Integer> recipeIds, long target,
                                          craft.ForgeSettings settings,
                                          Function<CraftingProfitService.ForgeProjectData, Boolean> sign,
                                          KeyedAdmission keyed, application.access.AccountContext readContext) throws Exception {
        String requestId = UUID.randomUUID().toString();
        CalculationInputVersions captured;
        Map<Integer, Boolean> margins = null;
        ProfitResultCache.Claim<Map<Integer, Boolean>> claim = null;
        verifyProof(keyed);
        boolean wallet = walletAuthorized(readContext, keyed);
        try (ProfitInputSession session = sessions.open(scope).authorizeWallet(wallet)) {
            CraftingProfitService service = profitServices.apply(session);
            java.util.Set<Integer> pathIds = service.forgeProjectPriceIds(recipeIds, settings);
            captured = capture(session, scope, wallet, null, recipeIds.get(0), pathIds, settings);
            if (captured.usable()) {
                ProfitResultCache.Key key = new ProfitResultCache.Key(scope.id().toString(), "pathMargins|" + tileKey + "|" + target
                        + "|" + settings.fingerprint() + "|wallet=" + wallet + "|" + captured.inputsId());
                claim = pathMargins.claim(key);
                if (claim.hit() != null) {
                    margins = claim.hit();
                } else if (claim.leader()) {
                    try {
                        Map<Integer, Boolean> signs = new LinkedHashMap<>();
                        recipeIds.forEach(id -> signs.put(id, null));
                        service.planForgeProjects(recipeIds, target, settings).forEach((id, data) -> signs.put(id, sign.apply(data)));
                        margins = java.util.Collections.unmodifiableMap(signs);
                    } catch (Throwable failure) {
                        pathMargins.fail(key, claim, failure);
                        throw failure;
                    }
                    pathMargins.complete(key, claim, margins, cacheable(captured));
                }
            }
        }
        if (claim != null && claim.hit() == null && !claim.leader()) margins = await(claim.flight());
        return new PathMarginsOutcome(margins, describe(requestId, captured, margins != null, scope, keyed));
    }

    /** One selected Forge project over one account snapshot; {@code data} is null when no usable cached inputs existed. */
    public record ForgeProjectOutcome(CraftingProfitService.ForgeProjectData data, boolean unknownRecipe,
                                      CalculationFreshness freshness) {
        public boolean hasResult() { return data != null; }
    }

    /**
     * Exact planning of one Forge project in one account-scoped snapshot. Same freshness/admission contract as
     * {@link #profit}: a keyless request is a pure cached read and admits no account work.
     */
    public ForgeProjectOutcome forgeProject(AccountScope scope, int recipeId, long target, KeyedAdmission keyed,
                                            application.access.AccountContext readContext) throws Exception {
        return forgeProject(scope, recipeId, target, craft.ForgeSettings.DEFAULT, keyed, readContext);
    }

    public ForgeProjectOutcome forgeProject(AccountScope scope, int recipeId, long target, craft.ForgeSettings settings,
                                            KeyedAdmission keyed, application.access.AccountContext readContext) throws Exception {
        String requestId = UUID.randomUUID().toString();
        CalculationInputVersions captured;
        CraftingProfitService.ForgeProjectData data = null;
        // An unknown recipe is a structural fact, independent of account data: reject before proof, capture, refresh
        // admission or planning (forgeProjectItemIds returns null before any graph/price read for such an id).
        try (ProfitInputSession probe = sessions.open(scope)) {
            if (profitServices.apply(probe).forgeProjectItemIds(recipeId) == null) {
                return new ForgeProjectOutcome(null, true, null);
            }
        }
        verifyProof(keyed);
        boolean wallet = walletAuthorized(readContext, keyed);
        try (ProfitInputSession session = sessions.open(scope).authorizeWallet(wallet)) {
            CraftingProfitService service = profitServices.apply(session);
            // Source identity and price demand are this project's own public path, never the ordinary set or the
            // whole catalogue.
            java.util.Set<Integer> pathIds = service.forgeProjectPriceIds(recipeId, settings);
            if (pathIds == null) pathIds = java.util.Set.of();
            captured = capture(session, scope, wallet, null, recipeId, pathIds, settings);
            if (captured.usable()) data = service.planForgeProject(recipeId, target, settings);
        }
        return new ForgeProjectOutcome(data, false, describe(requestId, captured, data != null, scope, keyed));
    }

    /**
     * Joins the coverage of the order books the calculation needed to the captured identity (AC-OB-10), read from
     * the same snapshot. Nothing needed (or no database connection) leaves the identity unchanged.
     */
    private CalculationInputVersions withOrderBooks(ProfitInputSession session, CalculationInputVersions captured,
                                                    java.util.stream.Stream<craft.OrderBookResult> results)
            throws DataStoreException {
        Set<Integer> ids = new java.util.TreeSet<>();
        results.filter(java.util.Objects::nonNull).forEach(r -> ids.addAll(r.itemIds()));
        if (ids.isEmpty()) return captured;
        if (orderBookCoverageReader != null) {
            return captured.withOrderBooks(orderBookCoverageReader.apply(ids), ids);
        }
        if (session.connection() == null) return captured;
        return DataStoreException.translate(() -> captured.withOrderBooks(
                new CalculationInputVersions.DatabaseOrderBookCoverageReader().read(session.connection(), ids),
                repo.tp.OrderBookRepository.staleOrMissing(session.connection(), ids)));
    }

    /** Replaces the database read of order-book coverage (package-private, for tests without a connection). */
    Function<Set<Integer>, CalculationFreshness.PriceCoverage> orderBookCoverageReader;

    /** Validated session authority; a presented key must additionally have proved its own wallet scope. */
    private static boolean walletAuthorized(application.access.AccountContext context, KeyedAdmission keyed) {
        if (context == null || !context.permits(application.access.AccountOperation.WALLET_READ)) return false;
        if (keyed == null) return true;
        var proof = keyed.proof().get();
        return proof != null && proof.credentialScope() != null
                && proof.credentialScope().permits(application.access.AccountOperation.WALLET_READ);
    }

    /**
     * A presented key is proven before any account work or activity: a definitive rejection
     * ({@link ScopedAccountRefreshCoordinator.Rejected}) reaches the caller instead of a calculation.
     */
    private void verifyProof(KeyedAdmission keyed) {
        if (keyed == null || scopedRefresh == null) return;
        keyed.proof().set(scopedRefresh.verify(keyed.context(), keyed.sessionId(), keyed.apiKey(),
                CalculationInputVersions.REQUIRED_ACCOUNT_SOURCES));
    }

    /** The scoped capture: this account's markers and generations, plus the shared quote coverage. */
    private CalculationInputVersions capture(ProfitInputSession session, AccountScope scope, boolean wallet,
                                             CraftingSettings settings) throws DataStoreException {
        return capture(session, scope, wallet, settings, null, null, null);
    }

    /** {@code projectPathIds} non-null = a Forge project source: price coverage/identity over exactly those ids. */
    private CalculationInputVersions capture(ProfitInputSession session, AccountScope scope, boolean wallet,
                                             CraftingSettings settings, Integer projectRecipeId,
                                             java.util.Set<Integer> projectPathIds, craft.ForgeSettings forgeSettings)
            throws DataStoreException {
        return DataStoreException.translate(() -> readCapture(session, scope, wallet, settings, projectRecipeId,
                projectPathIds, forgeSettings));
    }

    private CalculationInputVersions readCapture(ProfitInputSession session, AccountScope scope, boolean wallet,
                                                 CraftingSettings settings, Integer projectRecipeId,
                                                 java.util.Set<Integer> projectPathIds,
                                                 craft.ForgeSettings forgeSettings) throws Exception {
        Instant evaluatedAt = clock.instant();
        session.withWalletFreshness(evaluatedAt, accountMaxAge);
        Set<String> sources = new java.util.LinkedHashSet<>(CalculationInputVersions.REQUIRED_ACCOUNT_SOURCES);
        if (wallet) sources.add(repo.AccountSyncStateRepository.WALLET);
        Map<String, AccountSourceStateRepository.SourceState> states = accountSourceStates.read(
                session.connection(), scope, sources);

        Map<String, Instant> versions = new LinkedHashMap<>();
        Map<String, Long> generations = new LinkedHashMap<>();
        states.forEach((source, state) -> {
            versions.put(source, state.completedAt());
            generations.put(source, state.generation());
        });

        if (projectPathIds != null) {
            CalculationFreshness.PriceCoverage coverage =
                    priceCoverage.readExplicit(session.connection(), scope, projectPathIds);
            String identity = "project=" + projectRecipeId + "|" + parser.MysticForgeCatalogLoader.bundled().fingerprint()
                    + "|" + craft.VendorAcquisitions.fingerprint()
                    + "|" + craft.CatalogVendors.fingerprint(parser.MysticForgeCatalogLoader.bundled()) + "|" + craft.ForgeReferenceRecipes.fingerprint()
                    + "|ids=" + projectPathIds + (forgeSettings == null ? "" : "|" + forgeSettings.fingerprint());
            boolean metadataGap = priceCoverage.metadataIncomplete(session.connection(), projectPathIds);
            return new CalculationInputVersions(scope.id(), versions, generations, coverage, accountMaxAge,
                    evaluatedAt).withWalletTracked(wallet).withProject(identity, projectPathIds)
                    .withProjectMetadataIncomplete(metadataGap);
        }
        CalculationFreshness.PriceCoverage coverage = priceCoverage.read(session.connection(), scope);
        return new CalculationInputVersions(scope.id(), versions, generations, coverage, accountMaxAge,
                evaluatedAt).withWalletTracked(wallet);
    }

    /**
     * The scoped envelope: describes the captured account and generations. Needed account refreshes
     * are admitted only through the credential-aware {@link ScopedAccountRefreshCoordinator} for a
     * keyed request; a cached read with no key admits nothing, uses no configured credential and
     * reports {@link #CREDENTIAL_REQUIRED} instead. Shared Trading Post quotes are account-free and
     * need no key, so their refresh is admitted without one.
     */
    private CalculationFreshness describe(String requestId,
                                                CalculationInputVersions captured,
                                                boolean resultAvailable,
                                                AccountScope scope,
                                                KeyedAdmission keyed) {
        List<CalculationFreshness.RefreshFailure> failures = new ArrayList<>();
        List<CalculationFreshness.OutstandingRefresh> outstanding = new ArrayList<>();
        Set<String> needing = captured.sourcesNeedingRefresh();
        if (!needing.isEmpty()) {
            if (keyed == null || scopedRefresh == null) {
                failures.add(new CalculationFreshness.RefreshFailure(CalculationFreshness.RefreshKind.ACCOUNT,
                        null, CREDENTIAL_REQUIRED,
                        "Account sources " + needing
                                + " need a refresh; no GW2 key was supplied, so none was admitted", true));
            } else {
                // Proof was verified before any work; a late rejection (revocation or outage during
                // the calculation) propagates as API-010 401/403/503 rather than a calculation.
                ScopedAccountRefreshCoordinator.Admission admission = scopedRefresh.require(
                        keyed.context(), keyed.sessionId(), keyed.apiKey(), needing, keyed.proof().get());
                outstanding.add(new CalculationFreshness.OutstandingRefresh(
                        CalculationFreshness.RefreshKind.ACCOUNT, admission.sources(), admission.taskId(),
                        stateOf(admission.taskId()), admission.reuse()));
            }
        }
        if (!captured.coverage().covered() || captured.projectMetadataIncomplete()) {
            // A selected project also needs admission when its ingredient metadata is incomplete although quotes are fresh.
            // Trading Post quotes are shared, account-free data and need no key, so the on-demand
            // shared refresh is admitted without a key.
            // A project demands exactly its own path ids on the shared single-flight run; ordinary calculations
            // keep the ordinary scoped demand.
            TradingPostRefreshCoordinator.Admission admission = captured.forgeEnabled()
                    ? priceRefresh.requireItems(captured.projectPriceIds(), scope)
                    : priceRefresh.requireProfitCoverage(scope);
            outstanding.add(new CalculationFreshness.OutstandingRefresh(
                    CalculationFreshness.RefreshKind.TRADING_POST, Set.of(), admission.taskId(),
                    stateOf(admission.taskId()), admission.reuse()));
            priceRefresh.lastFailure().ifPresent(failures::add);
            unknownTask(CalculationFreshness.RefreshKind.TRADING_POST, admission.taskId())
                    .ifPresent(failures::add);
        }
        if (!captured.orderBooksCovered()) {
            // Every request re-admits the still-missing books, whether or not a refresh task is running: a demand
            // rejected while the previous task completes is retried on the next poll. Never awaited.
            TradingPostRefreshCoordinator.Admission admission = priceRefresh.requireOrderBooks(captured.orderBookPendingIds());
            outstanding.add(new CalculationFreshness.OutstandingRefresh(
                    CalculationFreshness.RefreshKind.TRADING_POST, Set.of(), admission.taskId(),
                    stateOf(admission.taskId()), admission.reuse()));
            priceRefresh.lastOrderBookFailure().ifPresent(failures::add);
        }
        return new CalculationFreshness(
                requestId,
                captured.calculationId(),
                captured.evaluatedAt(),
                !resultAvailable || !captured.confirmedCurrent(),
                resultAvailable,
                captured.accountSources(),
                captured.coverage(),
                List.copyOf(outstanding),
                List.copyOf(failures),
                captured.accountId(),
                captured.accountGenerations());
    }

    private String stateOf(String taskId) {
        if (taskId == null) return "NONE";
        return tasks.find(taskId).map(BackgroundTasks.Status::state).orElse("UNKNOWN");
    }

    /**
     * A task identifier this process can no longer resolve — evicted, or lost to a restart — is
     * reported as a bounded, actionable recovery item rather than left for the client to poll
     * forever.
     */
    private Optional<CalculationFreshness.RefreshFailure> unknownTask(
            CalculationFreshness.RefreshKind kind, String taskId) {
        if (taskId == null || tasks.find(taskId).isPresent()) return Optional.empty();
        return Optional.of(new CalculationFreshness.RefreshFailure(kind, taskId, "TASK_UNKNOWN",
                "The refresh task is no longer known to this backend; request the calculation again to restart it",
                true));
    }
}
