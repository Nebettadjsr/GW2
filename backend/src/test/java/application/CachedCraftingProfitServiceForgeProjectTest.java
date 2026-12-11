package application;

import application.access.AccountContext;
import craft.ForgeSettings;
import domain.access.AccountGrant;
import model.AccountScope;
import org.junit.jupiter.api.Test;
import repo.AccountSourceStateRepository;
import repo.AccountSyncStateRepository;
import sync.TradingPostPriceRefreshGateway;

import java.lang.reflect.Constructor;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * STORY-COV-014: the Forge-project use case of the REAL {@link CachedCraftingProfitService}. Expected behavior comes
 * from the method's documented contract: an unknown recipe is rejected before proof, capture, admission or planning;
 * a keyless request is a pure cached read; a project's price demand is exactly its own path ids; the wallet is read
 * only when the validated session (and a presented key) is allowed to; unusable inputs yield no result, not an empty one.
 */
class CachedCraftingProfitServiceForgeProjectTest {

    private static final Instant NOW = Instant.parse("2026-10-25T12:00:00Z");
    private static final Instant FRESH_AT = NOW.minus(Duration.ofMinutes(3));
    private static final int KNOWN_RECIPE = -3105801;
    private static final int UNKNOWN_RECIPE = -1;
    private static final String KEY = "TEST-KEY-NOT-REAL";

    private final List<String> events = new ArrayList<>();
    private final FakeBackgroundTasks tasks = new FakeBackgroundTasks();
    private final List<Set<String>> readSources = new ArrayList<>();
    private final List<Set<Integer>> explicitCoverageIds = new ArrayList<>();
    private final List<Boolean> walletAuthorizations = new ArrayList<>();
    private final List<List<Integer>> batchPlans = new ArrayList<>();
    private final List<Long> plannedTargets = new ArrayList<>();
    private final List<ForgeSettings> plannedSettings = new ArrayList<>();
    private final List<Set<String>> verified = new ArrayList<>();

    private Set<Integer> pathIds = Set.of(19976, 12976);
    private boolean unknown;
    private boolean metadataIncomplete;
    private boolean neverPublished;

    private final TradingPostPriceRefreshGateway noQuotes = new TradingPostPriceRefreshGateway() {
        @Override public void syncTpPricesForProfit() { }
        @Override public void syncTpPricesForProfit(AccountScope scope) { }
    };

    private ProfitInputSession session(AccountScope scope) {
        Connection con = (Connection) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                    if (method.getName().equals("close")) events.add("close");
                    if (method.getName().equals("toString")) return "recording-connection";
                    if (method.getReturnType() == boolean.class) return false;
                    return null;
                });
        try {
            Constructor<ProfitInputSession> ctor =
                    ProfitInputSession.class.getDeclaredConstructor(Connection.class, AccountScope.class);
            ctor.setAccessible(true);
            return ctor.newInstance(con, scope);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private CachedCraftingProfitService service() {
        CalculationInputVersions.PriceCoverageReader coverage = new CalculationInputVersions.PriceCoverageReader() {
            @Override public CalculationFreshness.PriceCoverage read(Connection con, AccountScope scope) {
                events.add("ordinary-coverage");
                return covered();
            }
            @Override public CalculationFreshness.PriceCoverage readExplicit(Connection con, AccountScope scope, Set<Integer> ids) {
                events.add("explicit-coverage");
                explicitCoverageIds.add(Set.copyOf(ids));
                return covered();
            }
            @Override public boolean metadataIncomplete(Connection con, Set<Integer> ids) { return metadataIncomplete; }
        };
        return new CachedCraftingProfitService(
                scope -> { events.add("open"); return session(scope); },
                s -> new CraftingProfitService(null, null, null, null, null, null, null, s) {
                    @Override public Set<Integer> forgeProjectItemIds(int recipeId) {
                        return unknown || recipeId == UNKNOWN_RECIPE ? null : pathIds;
                    }
                    @Override public Set<Integer> forgeProjectPriceIds(int recipeId, ForgeSettings settings) {
                        return pathIds;
                    }
                    @Override public Set<Integer> forgeProjectPriceIds(java.util.Collection<Integer> recipeIds, ForgeSettings settings) {
                        return pathIds;
                    }
                    @Override public Map<Integer, ForgeProjectData> planForgeProjects(java.util.Collection<Integer> recipeIds,
                                                                                      long target, ForgeSettings settings) {
                        events.add("plan-tile");
                        batchPlans.add(List.copyOf(recipeIds));
                        Map<Integer, ForgeProjectData> out = new LinkedHashMap<>();
                        recipeIds.forEach(id -> out.put(id, new ForgeProjectData(null, false, false, target, Map.of(), Map.of(), false)));
                        return out;
                    }
                    @Override public ForgeProjectData planForgeProject(int recipeId, long target, ForgeSettings settings) {
                        events.add("plan");
                        walletAuthorizations.add(s.walletAuthorized());
                        plannedTargets.add(target);
                        plannedSettings.add(settings);
                        return new ForgeProjectData(null, false, false, target, Map.of(), Map.of(), s.walletAuthorized());
                    }
                },
                (con, scope, sources) -> {
                    events.add("read");
                    readSources.add(Set.copyOf(sources));
                    Map<String, AccountSourceStateRepository.SourceState> states = new LinkedHashMap<>();
                    for (String src : sources) {
                        if (neverPublished && src.equals(AccountSyncStateRepository.BANK)) continue;
                        states.put(src, new AccountSourceStateRepository.SourceState(src, 5L, FRESH_AT));
                    }
                    return states;
                },
                coverage,
                new TradingPostRefreshCoordinator(new TradingPostPriceRefreshService(noQuotes), tasks),
                tasks, Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofMinutes(15));
    }

    private static CalculationFreshness.PriceCoverage covered() {
        return new CalculationFreshness.PriceCoverage(2, 2, 0, 0, FRESH_AT, FRESH_AT, true, "q");
    }

    private static AccountContext context(AccountScope scope, AccountGrant... grants) {
        return new AccountContext(scope.id().toString(), Set.of(grants), Set.of(), "test", NOW.plus(Duration.ofHours(1)));
    }

    @Test
    void unknownRecipeIsRejectedBeforeProofCaptureAdmissionOrPlanning() throws Exception {
        AccountScope scope = AccountScope.of(UUID.randomUUID());
        CachedCraftingProfitService.KeyedAdmission keyed = new CachedCraftingProfitService.KeyedAdmission(
                context(scope, AccountGrant.ACCOUNT), "s", KEY);

        var outcome = service().forgeProject(scope, UNKNOWN_RECIPE, 1, keyed, keyed.context());

        assertTrue(outcome.unknownRecipe());
        assertFalse(outcome.hasResult());
        assertNull(outcome.freshness(), "an unknown recipe has no freshness envelope");
        assertEquals(List.of("open", "close"), events, "only the structural probe ran; nothing was read or planned");
    }

    @Test
    void keylessRequestWithCurrentInputsPlansTheTargetOverExactlyTheProjectPath() throws Exception {
        AccountScope scope = AccountScope.of(UUID.randomUUID());

        var outcome = service().forgeProject(scope, KNOWN_RECIPE, 3, null, null);

        assertFalse(outcome.unknownRecipe());
        assertTrue(outcome.hasResult());
        assertEquals(3L, outcome.data().requestedTarget());
        assertEquals(List.of(3L), plannedTargets);
        assertEquals(List.of(ForgeSettings.DEFAULT), plannedSettings, "the three-argument form plans with the default settings");
        assertEquals(List.of(Set.of(19976, 12976)), explicitCoverageIds, "price coverage is over the project's own path ids");
        assertFalse(events.contains("ordinary-coverage"), "the ordinary scoped set is never consulted for a project");
        assertFalse(outcome.freshness().provisional());
        assertTrue(outcome.freshness().outstandingWork().isEmpty());
        assertTrue(outcome.freshness().failures().isEmpty());
        assertEquals(List.of(false), walletAuthorizations, "no validated context: the wallet is not read");
        assertFalse(readSources.get(0).contains(AccountSyncStateRepository.WALLET));
    }

    @Test
    void sourceNeverPublishedGivesNoResultAndANoKeyFailureWithoutAdmission() throws Exception {
        AccountScope scope = AccountScope.of(UUID.randomUUID());
        neverPublished = true;

        var outcome = service().forgeProject(scope, KNOWN_RECIPE, 1, null, null);

        assertFalse(outcome.hasResult(), "no usable input: no fabricated empty plan");
        assertFalse(outcome.unknownRecipe());
        assertFalse(events.contains("plan"));
        assertTrue(outcome.freshness().provisional());
        assertEquals(CachedCraftingProfitService.CREDENTIAL_REQUIRED, outcome.freshness().failures().get(0).code());
    }

    @Test
    void incompleteItemMetadataAdmitsASharedPriceRefreshForTheProjectPathEvenWithFreshQuotes() throws Exception {
        AccountScope scope = AccountScope.of(UUID.randomUUID());
        metadataIncomplete = true;

        var outcome = service().forgeProject(scope, KNOWN_RECIPE, 1, null, null);

        assertTrue(outcome.hasResult(), "the plan is still shown; the refresh is reported alongside it");
        assertTrue(outcome.freshness().provisional());
        assertEquals(1, outcome.freshness().outstandingWork().size());
        assertEquals(CalculationFreshness.RefreshKind.TRADING_POST, outcome.freshness().outstandingWork().get(0).kind());
    }

    @Test
    void nullPathIdsFromThePlannerAreTreatedAsAnEmptyDemand() throws Exception {
        AccountScope scope = AccountScope.of(UUID.randomUUID());
        pathIds = null;
        // forgeProjectItemIds must still be non-null for a known recipe, so use a service whose price ids are null.
        CachedCraftingProfitService svc = new CachedCraftingProfitService(
                s -> session(s),
                s -> new CraftingProfitService(null, null, null, null, null, null, null, s) {
                    @Override public Set<Integer> forgeProjectItemIds(int recipeId) { return Set.of(1); }
                    @Override public Set<Integer> forgeProjectPriceIds(int recipeId, ForgeSettings settings) { return null; }
                    @Override public ForgeProjectData planForgeProject(int recipeId, long target, ForgeSettings settings) {
                        return new ForgeProjectData(null, false, false, target, Map.of(), Map.of(), false);
                    }
                },
                (con, sc, sources) -> {
                    Map<String, AccountSourceStateRepository.SourceState> states = new LinkedHashMap<>();
                    for (String src : sources) states.put(src, new AccountSourceStateRepository.SourceState(src, 5L, FRESH_AT));
                    return states;
                },
                new CalculationInputVersions.PriceCoverageReader() {
                    @Override public CalculationFreshness.PriceCoverage read(Connection con, AccountScope sc) { return covered(); }
                    @Override public CalculationFreshness.PriceCoverage readExplicit(Connection con, AccountScope sc, Set<Integer> ids) {
                        explicitCoverageIds.add(Set.copyOf(ids));
                        return covered();
                    }
                },
                new TradingPostRefreshCoordinator(new TradingPostPriceRefreshService(noQuotes), tasks),
                tasks, Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofMinutes(15));

        var outcome = svc.forgeProject(scope, KNOWN_RECIPE, 1, null, null);

        assertTrue(outcome.hasResult());
        assertEquals(List.of(Set.<Integer>of()), explicitCoverageIds);
    }

    @Test
    void walletIsReadOnlyForASessionWithTheWalletGrant() throws Exception {
        AccountScope scope = AccountScope.of(UUID.randomUUID());

        var withWallet = service().forgeProject(scope, KNOWN_RECIPE, 1, null,
                context(scope, AccountGrant.ACCOUNT, AccountGrant.WALLET));
        assertTrue(withWallet.hasResult());
        assertEquals(List.of(true), walletAuthorizations);
        assertTrue(readSources.get(0).contains(AccountSyncStateRepository.WALLET), "the wallet marker is part of the capture");

        walletAuthorizations.clear();
        readSources.clear();
        service().forgeProject(scope, KNOWN_RECIPE, 1, null, context(scope, AccountGrant.ACCOUNT));
        assertEquals(List.of(false), walletAuthorizations, "a session without the wallet grant never reads the wallet");
        assertFalse(readSources.get(0).contains(AccountSyncStateRepository.WALLET));
    }

    @Test
    void aPresentedKeyMustItselfCoverTheWalletBeforeTheWalletIsRead() throws Exception {
        AccountScope scope = AccountScope.of(UUID.randomUUID());
        AccountContext sessionCtx = context(scope, AccountGrant.ACCOUNT, AccountGrant.WALLET);
        AccountContext narrowKey = context(scope, AccountGrant.ACCOUNT);
        AccountContext walletKey = context(scope, AccountGrant.ACCOUNT, AccountGrant.WALLET);

        // A key whose proof covers the wallet: wallet read. A key that proves only the account: not read.
        // No coordinator is bound, so the proof is supplied by the request-local reference directly.
        var wide = new CachedCraftingProfitService.KeyedAdmission(sessionCtx, "s", KEY);
        wide.proof().set(new application.access.AccountAccessService.KeyedProof(walletKey));
        service().forgeProject(scope, KNOWN_RECIPE, 1, wide, sessionCtx);

        var narrow = new CachedCraftingProfitService.KeyedAdmission(sessionCtx, "s", KEY);
        narrow.proof().set(new application.access.AccountAccessService.KeyedProof(narrowKey));
        service().forgeProject(scope, KNOWN_RECIPE, 1, narrow, sessionCtx);

        var unproved = new CachedCraftingProfitService.KeyedAdmission(sessionCtx, "s", KEY);
        service().forgeProject(scope, KNOWN_RECIPE, 1, unproved, sessionCtx);

        var noScope = new CachedCraftingProfitService.KeyedAdmission(sessionCtx, "s", KEY);
        noScope.proof().set(new application.access.AccountAccessService.KeyedProof(null));
        service().forgeProject(scope, KNOWN_RECIPE, 1, noScope, sessionCtx);

        assertEquals(List.of(true, false, false, false), walletAuthorizations);
    }

    @Test
    void keyedAdmissionNeverPrintsTheApiKey() {
        AccountScope scope = AccountScope.of(UUID.randomUUID());
        String text = new CachedCraftingProfitService.KeyedAdmission(context(scope, AccountGrant.ACCOUNT), "s", KEY).toString();

        assertFalse(text.contains(KEY));
        assertTrue(text.contains("<redacted>"));
    }

    @Test
    void forgeProjectVerifiesAPresentedKeyBeforeAnyCapture() throws Exception {
        AccountScope scope = AccountScope.of(UUID.randomUUID());
        AccountContext ctx = context(scope, AccountGrant.ACCOUNT);
        var keyed = new CachedCraftingProfitService.KeyedAdmission(ctx, "s", KEY);
        var svc = service().withScopedRefresh(new ScopedAccountRefreshCoordinator(null, tasks, null, null) {
            @Override public application.access.AccountAccessService.KeyedProof verify(AccountContext c, String sid,
                                                                                    String key, Set<String> sources) {
                events.add("verify");
                verified.add(Set.copyOf(sources));
                return new application.access.AccountAccessService.KeyedProof(c);
            }
        });

        svc.forgeProject(scope, KNOWN_RECIPE, 1, keyed, ctx);

        assertTrue(events.indexOf("verify") > events.indexOf("close"), "proof follows the structural probe");
        assertTrue(events.indexOf("verify") < events.indexOf("read"), "and precedes every account read");
        assertEquals(List.of(CalculationInputVersions.REQUIRED_ACCOUNT_SOURCES), verified);
    }

    /** STORY-CRAFT-458: one capture and one batched plan answer a whole tile; the sign comes from the supplied function, in tile order. */
    @Test
    void pathMarginsPlansTheWholeTileOnceAndMapsEachProjectToItsSign() throws Exception {
        AccountScope scope = AccountScope.of(UUID.randomUUID());

        var outcome = service().pathMargins(scope, "tile", List.of(-1, -2, -3), 1, ForgeSettings.DEFAULT,
                data -> data.requestedTarget() == 1 ? Boolean.TRUE : null, null, null);

        assertEquals(List.of(List.of(-1, -2, -3)), batchPlans, "one batched plan over the union, not one plan per path");
        assertEquals(List.of(Set.of(19976, 12976)), explicitCoverageIds, "one capture for the whole tile");
        assertEquals(Map.of(-1, true, -2, true, -3, true), outcome.margins());
        assertEquals(List.of(-1, -2, -3), List.copyOf(outcome.margins().keySet()));
    }

    /** A second identical call is answered from the result cache: the counter of planned tiles stays at one. */
    @Test
    void aSecondIdenticalPathMarginsCallUsesTheCacheAndDifferentSettingsDoNot() throws Exception {
        AccountScope scope = AccountScope.of(UUID.randomUUID());
        CachedCraftingProfitService service = service();

        service.pathMargins(scope, "tile", List.of(-1, -2), 1, ForgeSettings.DEFAULT, data -> true, null, null);
        var second = service.pathMargins(scope, "tile", List.of(-1, -2), 1, ForgeSettings.DEFAULT, data -> false, null, null);
        assertEquals(1, batchPlans.size(), "the second identical call planned nothing");
        assertEquals(Map.of(-1, true, -2, true), second.margins(), "it returned the cached signs");

        service.pathMargins(scope, "tile", List.of(-1, -2), 2, ForgeSettings.DEFAULT, data -> true, null, null);
        assertEquals(2, batchPlans.size(), "another target is another key");
        service.forgetAccount(scope);
        service.pathMargins(scope, "tile", List.of(-1, -2), 1, ForgeSettings.DEFAULT, data -> true, null, null);
        assertEquals(3, batchPlans.size(), "forgetting the account clears the cache");
    }

    @Test
    void pathMarginsWithoutUsableInputsHaveNoSignsAndPlanNothing() throws Exception {
        neverPublished = true;

        var outcome = service().pathMargins(AccountScope.of(UUID.randomUUID()), "tile", List.of(-1, -2), 1,
                ForgeSettings.DEFAULT, data -> true, null, null);

        assertNull(outcome.margins());
        assertTrue(batchPlans.isEmpty());
        assertTrue(outcome.freshness().provisional());
    }
}
