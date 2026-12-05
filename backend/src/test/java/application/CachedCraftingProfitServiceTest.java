package application;

import craft.CraftResult;
import craft.CraftingSettings;
import craft.Recipe;
import model.AccountScope;
import repo.AccountSourceStateRepository;
import org.junit.jupiter.api.Test;
import repo.AccountSyncStateRepository;
import repo.DiscChoice;
import sync.TradingPostPriceRefreshGateway;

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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * STORY-APP-014 acceptance criteria 1, 2, 3 and 4: the cached-result contract for Crafting Profit.
 *
 * <p>The matrix below covers fresh inputs, expired account inputs, expired Trading Post quotes, both
 * expired, a successfully synchronized but empty source and a source that never synchronized. The
 * clock is fixed, the input versions are stated by the test rather than read from a database, and
 * the refresh gateways are held closed on a latch — so when a case asserts that the ordinary result
 * came back, it is asserting that it came back <em>without</em> upstream work having been allowed to
 * finish, which is the whole point of the contract.
 */
class CachedCraftingProfitServiceTest {

    private static final AccountScope SCOPE = AccountScope.of("50000000-0000-0000-0000-000000000005");
    private static final Instant NOW = Instant.parse("2026-10-12T12:00:00Z");
    private static final Instant FRESH_AT = NOW.minus(Duration.ofMinutes(3));
    private static final Instant EXPIRED_AT = NOW.minus(Duration.ofHours(4));
    private static final Duration MAX_AGE = Duration.ofMinutes(15);

    private static final Recipe RECIPE = new Recipe(7, 100, 2, 275, "Artificer", List.of());
    private static final CraftResult RESULT = new CraftResult(
            100, "Artificer", 4, Map.of(), Map.of(), 1_234, 56, 7_890, 700, 2_800, null);

    private final FakeBackgroundTasks tasks = new FakeBackgroundTasks();
    private final HeldPriceGateway priceGateway = new HeldPriceGateway();
    private final TradingPostRefreshCoordinator priceRefresh =
            new TradingPostRefreshCoordinator(new TradingPostPriceRefreshService(priceGateway), tasks);

    private final Map<String, Instant> versions = new LinkedHashMap<>();
    private final StubProfitServices profitServices = new StubProfitServices();
    private CalculationFreshness.PriceCoverage coverage = covered();
    private long generation = 1L;

    // ---------- the freshness matrix ----------

    @Test
    void freshInputsProduceAFinalResultAndAdmitNoRefreshAtAll() throws Exception {
        allSourcesAt(FRESH_AT);

        CachedCraftingProfitService.ProfitOutcome outcome = service().profit(SCOPE, DiscChoice.all(), settings());

        assertTrue(outcome.hasResult());
        assertEquals(1, outcome.data().visibleRecipes().size());
        assertFalse(outcome.freshness().provisional(), "confirmed-current inputs make the result final");
        assertTrue(outcome.freshness().resultAvailable());
        assertEquals(List.of(), outcome.freshness().outstandingWork());
        assertEquals(List.of(), tasks.operations(), "a fresh page must trigger no upstream fetch");
        for (CalculationFreshness.SourceFreshness source : outcome.freshness().accountSources()) {
            assertEquals(CalculationFreshness.SourceState.FRESH, source.state(), source.source());
            assertEquals(FRESH_AT, source.fetchedAt(), source.source());
        }
    }

    @Test
    void expiredAccountInputsStillReturnTheOrdinaryResultAndAdmitNoKeylessAccountRefresh() throws Exception {
        allSourcesAt(EXPIRED_AT);

        CachedCraftingProfitService.ProfitOutcome outcome = service().profit(SCOPE, DiscChoice.all(), settings());

        assertTrue(outcome.hasResult(), "expiry is not loss of the last successful data");
        assertEquals(4, outcome.data().resultsByRecipeId().get(7).craftableCount,
                "the economic result is the ordinary one, not a degraded placeholder");
        assertTrue(outcome.freshness().provisional());
        assertEquals(List.of(), outcome.freshness().outstandingWork());
        assertEquals(List.of(), tasks.operations(), "a cached read with no key admits no account work");
        CalculationFreshness.RefreshFailure failure = only(outcome.freshness().failures());
        assertEquals(CachedCraftingProfitService.CREDENTIAL_REQUIRED, failure.code());
        assertEquals(CalculationFreshness.RefreshKind.ACCOUNT, failure.kind());
        assertTrue(failure.retryable());
        for (CalculationFreshness.SourceFreshness source : outcome.freshness().accountSources()) {
            assertEquals(CalculationFreshness.SourceState.STALE, source.state(), source.source());
            assertEquals(EXPIRED_AT, source.fetchedAt(), source.source());
        }
    }

    @Test
    void expiredPricesStillReturnTheOrdinaryResultAndAdmitOnlyTradingPostWork() throws Exception {
        allSourcesAt(FRESH_AT);
        coverage = new CalculationFreshness.PriceCoverage(
                2_984, 2_000, 900, 84, EXPIRED_AT, FRESH_AT, false, "quotes-expired");
        priceGateway.hold();
        tasks.autoRun = true;

        CachedCraftingProfitService.ProfitOutcome outcome = service().profit(SCOPE, DiscChoice.all(), settings());

        assertTrue(outcome.hasResult());
        assertTrue(outcome.freshness().provisional());
        priceGateway.awaitEntered();
        assertTrue(priceGateway.stillInFlight(),
                "the result was answered while the quote fetch was still running");

        CalculationFreshness.OutstandingRefresh work = only(outcome.freshness().outstandingWork());
        assertEquals(CalculationFreshness.RefreshKind.TRADING_POST, work.kind());
        assertEquals(Set.of(), work.sources(), "TP work recomputes its own item set");
        assertEquals(List.of(TradingPostRefreshCoordinator.PROFIT_OPERATION), tasks.operations(),
                "fresh account sources must not be refreshed because prices expired");

        CalculationFreshness.PriceCoverage reported = outcome.freshness().tradingPost();
        assertFalse(reported.covered());
        assertEquals(2_984, reported.requiredItems());
        assertEquals(84, reported.missingItems(),
                "items with no stored quote are uncovered, never silently treated as answered");

        priceGateway.release();
        tasks.joinAll();
    }

    @Test
    void bothExpiredAdmitOnlyTheSharedQuoteRefreshAndReportTheMissingKey() throws Exception {
        allSourcesAt(EXPIRED_AT);
        coverage = uncovered();
        priceGateway.hold();
        tasks.autoRun = true;

        CachedCraftingProfitService.ProfitOutcome outcome = service().profit(SCOPE, DiscChoice.all(), settings());

        assertTrue(outcome.hasResult());
        assertTrue(outcome.freshness().provisional());
        priceGateway.awaitEntered();
        assertTrue(priceGateway.stillInFlight(),
                "the quote refresh may not have to finish before the cached result is answered");
        assertEquals(CalculationFreshness.RefreshKind.TRADING_POST,
                only(outcome.freshness().outstandingWork()).kind(),
                "account and price state stay distinguishable");
        assertEquals(CachedCraftingProfitService.CREDENTIAL_REQUIRED, only(outcome.freshness().failures()).code());
        assertEquals(List.of(TradingPostRefreshCoordinator.PROFIT_OPERATION), tasks.operations(),
                "no account operation without a key");

        priceGateway.release();
        tasks.joinAll();
    }

    @Test
    void aSuccessfullySynchronizedEmptySourceIsUsable() throws Exception {
        allSourcesAt(FRESH_AT);
        profitServices.canned = new CraftingProfitService.ProfitData(
                List.of(), List.of(), Map.of(), Map.of(), Map.of());

        CachedCraftingProfitService.ProfitOutcome outcome = service().profit(SCOPE, DiscChoice.all(), settings());

        assertTrue(outcome.hasResult(), "synchronized emptiness is an answer, not an absent source");
        assertEquals(0, outcome.data().visibleRecipes().size());
        assertFalse(outcome.freshness().provisional());
        assertEquals(List.of(), tasks.operations());
    }

    @Test
    void aSourceThatNeverSynchronizedProducesAPendingStateAndNoFabricatedResult() throws Exception {
        allSourcesAt(FRESH_AT);
        versions.remove(AccountSyncStateRepository.BANK);

        CachedCraftingProfitService.ProfitOutcome outcome = service().profit(SCOPE, DiscChoice.all(), settings());

        assertFalse(outcome.hasResult());
        assertNull(outcome.data(), "a missing source must not be synthesized as an empty one");
        assertEquals(0, profitServices.created.size(), "no calculation may run on absent inputs");
        assertTrue(outcome.freshness().provisional());
        assertFalse(outcome.freshness().resultAvailable());

        CalculationFreshness.SourceFreshness bank = sourceNamed(outcome, AccountSyncStateRepository.BANK);
        assertEquals(CalculationFreshness.SourceState.MISSING, bank.state());
        assertNull(bank.fetchedAt());
        assertEquals(List.of(), outcome.freshness().outstandingWork());
        assertEquals(CachedCraftingProfitService.CREDENTIAL_REQUIRED, only(outcome.freshness().failures()).code(),
                "the missing source is reported, and with no key nothing is admitted for it");
        assertEquals(List.of(), tasks.operations());
    }

    // ---------- what may and may not establish a final result ----------

    @Test
    void aSucceededRefreshTaskDoesNotMakeAResultFinalWhileTheMarkersAreStillStale() throws Exception {
        allSourcesAt(EXPIRED_AT);
        coverage = uncovered();
        CachedCraftingProfitService service = service();

        CachedCraftingProfitService.ProfitOutcome first = service.profit(SCOPE, DiscChoice.all(), settings());
        String taskId = only(first.freshness().outstandingWork()).taskId();
        tasks.finish(taskId); // succeeded, but it refreshed nothing in this fake

        CachedCraftingProfitService.ProfitOutcome second = service.profit(SCOPE, DiscChoice.all(), settings());

        assertTrue(second.freshness().provisional(),
                "freshness comes from the captured input versions, never from a task's success");
        assertEquals(CalculationFreshness.SourceState.STALE,
                sourceNamed(second, AccountSyncStateRepository.BANK).state());
    }

    @Test
    void aForgottenTaskIsReportedAsBoundedRecoveryInformation() throws Exception {
        allSourcesAt(FRESH_AT);
        coverage = uncovered();
        CachedCraftingProfitService service = service();

        CachedCraftingProfitService.ProfitOutcome first = service.profit(SCOPE, DiscChoice.all(), settings());
        String taskId = only(first.freshness().outstandingWork()).taskId();
        tasks.forget(taskId);

        CachedCraftingProfitService.ProfitOutcome second = service.profit(SCOPE, DiscChoice.all(), settings());

        CalculationFreshness.RefreshFailure failure = second.freshness().failures().stream()
                .filter(item -> "TASK_UNKNOWN".equals(item.code()))
                .findFirst().orElseThrow();
        assertEquals(CalculationFreshness.RefreshKind.TRADING_POST, failure.kind());
        assertTrue(failure.retryable());
        assertEquals("UNKNOWN", only(second.freshness().outstandingWork()).taskState());
    }

    // ---------- the envelope describes the captured inputs ----------

    @Test
    void theEnvelopeReportsTheVersionsCapturedBeforeTheCalculationNotNewerOnes() throws Exception {
        allSourcesAt(EXPIRED_AT);
        // A refresh completes while the calculation is running: the envelope must still describe
        // what this calculation actually used.
        profitServices.onReload = () -> allSourcesAt(NOW);

        CachedCraftingProfitService.ProfitOutcome outcome = service().profit(SCOPE, DiscChoice.all(), settings());

        assertTrue(outcome.hasResult());
        for (CalculationFreshness.SourceFreshness source : outcome.freshness().accountSources()) {
            assertEquals(EXPIRED_AT, source.fetchedAt(),
                    source.source() + " must be the captured version, not one read afterwards");
        }
        assertTrue(outcome.freshness().provisional());
    }

    @Test
    void theCalculationIdNamesTheInputGenerationAndChangesOnlyWithIt() throws Exception {
        allSourcesAt(FRESH_AT);
        CachedCraftingProfitService service = service();

        String first = service.profit(SCOPE, DiscChoice.all(), settings()).freshness().calculationId();
        String again = service.profit(SCOPE, DiscChoice.all(), settings()).freshness().calculationId();
        assertEquals(first, again, "the same published versions must name the same generation");

        versions.put(AccountSyncStateRepository.CHARACTERS, FRESH_AT.plusSeconds(1));
        String afterAccountChange = service.profit(SCOPE, DiscChoice.all(), settings()).freshness().calculationId();
        assertNotEquals(first, afterAccountChange, "a changed account version is a new generation");

        coverage = new CalculationFreshness.PriceCoverage(
                99, 99, 0, 0, FRESH_AT, FRESH_AT, true, "quotes-a");
        String afterPriceChange = service.profit(SCOPE, DiscChoice.all(), settings()).freshness().calculationId();
        assertNotEquals(afterAccountChange, afterPriceChange,
                "a changed required item set is a new generation too");
    }

    @Test
    void anInteriorQuoteChangeIsANewGenerationEvenThoughEveryAggregateIsUnchanged() throws Exception {
        allSourcesAt(FRESH_AT);
        CachedCraftingProfitService service = service();

        String before = service.profit(SCOPE, DiscChoice.all(), settings()).freshness().calculationId();

        // One required item's quote changed: refetched between the oldest and the newest instant, or
        // rewritten with new numbers under its existing one. Every aggregate the envelope reports is
        // identical, so only the quote version can tell this generation from the previous one.
        coverage = covered("quotes-b");
        CachedCraftingProfitService.ProfitOutcome after = service.profit(SCOPE, DiscChoice.all(), settings());

        assertEquals(covered().requiredItems(), after.freshness().tradingPost().requiredItems());
        assertEquals(covered().freshItems(), after.freshness().tradingPost().freshItems());
        assertEquals(covered().staleItems(), after.freshness().tradingPost().staleItems());
        assertEquals(covered().missingItems(), after.freshness().tradingPost().missingItems());
        assertEquals(covered().oldestFetchedAt(), after.freshness().tradingPost().oldestFetchedAt());
        assertEquals(covered().newestFetchedAt(), after.freshness().tradingPost().newestFetchedAt());
        assertNotEquals(before, after.freshness().calculationId(),
                "a calculation that read different quotes is a different calculation");
    }

    @Test
    void detailAfterAnInteriorQuoteChangeReportsChangedInputsAndCarriesItsOwnRow() throws Exception {
        allSourcesAt(FRESH_AT);
        CachedCraftingProfitService service = service();
        String rowGeneration = service.profit(SCOPE, DiscChoice.all(), settings()).freshness().calculationId();

        // The caller now asks why the row it is showing says what it says. Meanwhile one interior
        // quote changed, leaving every coverage aggregate and both instants exactly as they were.
        coverage = covered("quotes-b");
        CraftResult recalculated = new CraftResult(
                100, "Artificer", 4, Map.of(), Map.of(), 1_300, 56, 7_890, 700, 2_800, null);
        profitServices.cannedRow = recalculated;

        CachedCraftingProfitService.ResolutionOutcome outcome =
                service.resolution(SCOPE, 7, DiscChoice.all(), settings(), rowGeneration);

        assertEquals(CachedCraftingProfitService.CONSISTENCY_RECALCULATED_FOR_CHANGED_INPUTS,
                outcome.consistency(),
                "a changed quote must not be reported as explaining the caller's older row");
        assertNotEquals(rowGeneration, outcome.freshness().calculationId());
        assertEquals(recalculated, outcome.detail().row(),
                "and the response must carry the row recalculated from the quotes it actually read");
    }

    @Test
    void requestIdsAreDistinctPerRequestSoALateAnswerCannotBeMistakenForTheCurrentOne() throws Exception {
        allSourcesAt(FRESH_AT);
        CachedCraftingProfitService service = service();

        String first = service.profit(SCOPE, DiscChoice.all(), settings()).freshness().requestId();
        String second = service.profit(SCOPE, DiscChoice.all(), settings()).freshness().requestId();

        assertNotEquals(first, second);
    }

    // ---------- resolution detail compatibility ----------

    @Test
    void detailExplainingTheCallersGenerationIsReportedAsAFreshCalculation() throws Exception {
        allSourcesAt(FRESH_AT);
        CachedCraftingProfitService service = service();
        String generation = service.profit(SCOPE, DiscChoice.all(), settings()).freshness().calculationId();

        CachedCraftingProfitService.ResolutionOutcome outcome =
                service.resolution(SCOPE, 7, DiscChoice.all(), settings(), generation);

        assertTrue(outcome.hasResult());
        assertEquals(CachedCraftingProfitService.CONSISTENCY_FRESH_CALCULATION, outcome.consistency());
        assertEquals(generation, outcome.freshness().calculationId());
    }

    @Test
    void detailComputedFromChangedInputsIsIdentifiedAndCarriesItsOwnMatchingRow() throws Exception {
        allSourcesAt(FRESH_AT);
        CachedCraftingProfitService service = service();
        String oldGeneration = service.profit(SCOPE, DiscChoice.all(), settings()).freshness().calculationId();

        versions.put(AccountSyncStateRepository.MATERIALS, FRESH_AT.plusSeconds(30));

        CachedCraftingProfitService.ResolutionOutcome outcome =
                service.resolution(SCOPE, 7, DiscChoice.all(), settings(), oldGeneration);

        assertTrue(outcome.hasResult());
        assertEquals(CachedCraftingProfitService.CONSISTENCY_RECALCULATED_FOR_CHANGED_INPUTS,
                outcome.consistency());
        assertNotEquals(oldGeneration, outcome.freshness().calculationId());
        assertEquals(RESULT, outcome.detail().row(),
                "the detail is paired with the row recalculated from its own generation");
    }

    @Test
    void detailWithoutAUsableSourceIsPendingRatherThanAFabricatedExplanation() throws Exception {
        allSourcesAt(FRESH_AT);
        versions.remove(AccountSyncStateRepository.CHARACTERS);

        CachedCraftingProfitService.ResolutionOutcome outcome =
                service().resolution(SCOPE, 7, DiscChoice.all(), settings(), null);

        assertFalse(outcome.hasResult());
        assertNull(outcome.detail());
        assertFalse(outcome.freshness().resultAvailable());
        assertEquals(0, profitServices.created.size());
    }

    // ---------- the calculation reads one captured session ----------

    @Test
    void everyCalculationGetsItsOwnServiceOverTheSessionThatCapturedItsVersions() throws Exception {
        allSourcesAt(FRESH_AT);
        CachedCraftingProfitService service = service();

        // Different requests: an identical one is answered from the result cache (see the cache tests below).
        service.profit(SCOPE, DiscChoice.all(), settings());
        service.profit(SCOPE, DiscChoice.all(), new CraftingSettings(true, false, 10_000, false, false, true));

        assertEquals(2, profitServices.created.size(), "one calculation service per distinct request");
        assertNotEquals(profitServices.created.get(0), profitServices.created.get(1));
        assertEquals(2, profitServices.sessions.size());
        assertNotEquals(profitServices.sessions.get(0), profitServices.sessions.get(1),
                "each request calculates over its own captured session");
    }

    // ---------- order books (STORY-APP-016 criterion 3) ----------

    @Test
    void everyRequestWithLoadingRowsReAdmitsTheMissingBooksAndReportsAnOutstandingRefresh() throws Exception {
        allSourcesAt(FRESH_AT);
        CraftResult loading = RESULT.withOrderBook(craft.OrderBookResult.loading(Set.of(206)));
        profitServices.canned = new CraftingProfitService.ProfitData(
                List.of(RECIPE), List.of(RECIPE), Map.of(RECIPE.recipeId, loading), Map.of(), Map.of());
        CachedCraftingProfitService service = service();
        service.orderBookCoverageReader =
                ids -> new CalculationFreshness.PriceCoverage(1, 0, 0, 1, null, null, false, "none");

        var first = service.profit(SCOPE, DiscChoice.all(), settings());
        var second = service.profit(SCOPE, DiscChoice.all(), settings());

        for (var outcome : List.of(first, second)) {
            assertTrue(outcome.freshness().provisional(), "missing books keep the page polling");
            assertEquals(1, outcome.freshness().outstandingWork().size());
            assertEquals(CalculationFreshness.RefreshKind.TRADING_POST,
                    outcome.freshness().outstandingWork().get(0).kind());
        }
        assertEquals(1, tasks.operations().stream().filter(o -> o.equals(TradingPostRefreshCoordinator.ORDER_BOOK_OPERATION)).count(),
                "the second demand coalesces into the running task");
        assertTrue(priceRefresh.refreshingOrderBooks());
        assertEquals(first.freshness().outstandingWork().get(0).taskId(),
                second.freshness().outstandingWork().get(0).taskId());
    }

    // ---------- per-row order-book identity of the detail verdict ----------

    private static CraftResult rowWithBooks(String booksVersion) {
        return RESULT.withOrderBook(craft.OrderBookResult.loading(Set.of(206)).withBooksVersion(booksVersion));
    }

    private CachedCraftingProfitService.ResolutionOutcome resolveWith(String rowBooks, String sentBooks, String detailBooks)
            throws Exception {
        allSourcesAt(FRESH_AT);
        CachedCraftingProfitService service = service();
        profitServices.cannedRow = rowWithBooks(rowBooks);
        String generation = service.profit(SCOPE, DiscChoice.all(), settings()).freshness().calculationId();
        profitServices.cannedRow = rowWithBooks(detailBooks);
        return service.resolution(SCOPE, 7, DiscChoice.all(), settings(), generation, sentBooks, null, null);
    }

    @Test
    void detailWithUnchangedInputsAndUnchangedBooksOfItsRowIsFresh() throws Exception {
        assertEquals(CachedCraftingProfitService.CONSISTENCY_FRESH_CALCULATION,
                resolveWith("books-1", "books-1", "books-1").consistency());
    }

    @Test
    void detailWhoseOwnRowsBookChangedIsRecalculatedSoThePageReplacesTheSelectedRow() throws Exception {
        var outcome = resolveWith("books-1", "books-1", "books-2");
        assertEquals(CachedCraftingProfitService.CONSISTENCY_RECALCULATED_FOR_CHANGED_INPUTS, outcome.consistency(),
                "a changed book changes the planned count the detail explains");
        assertEquals("books-2", outcome.detail().row().orderBook.booksVersion());
    }

    @Test
    void aChangedBookOfAnotherRowDoesNotMakeTheDetailRecalculated() throws Exception {
        allSourcesAt(FRESH_AT);
        CachedCraftingProfitService service = service();
        profitServices.cannedRow = rowWithBooks("books-1");
        String generation = service.profit(SCOPE, DiscChoice.all(), settings()).freshness().calculationId();
        // Another row's book arrives: the table-wide book coverage the detail reads differs, this row's books do not.
        service.orderBookCoverageReader =
                ids -> new CalculationFreshness.PriceCoverage(1, 1, 0, 0, null, null, true, "other-rows-book-changed");
        var outcome = service.resolution(SCOPE, 7, DiscChoice.all(), settings(), generation, "books-1", null, null);
        assertEquals(CachedCraftingProfitService.CONSISTENCY_FRESH_CALCULATION, outcome.consistency());
    }

    @Test
    void anOlderClientWithoutABooksVersionComparesTheInputsOnly() throws Exception {
        assertEquals(CachedCraftingProfitService.CONSISTENCY_FRESH_CALCULATION,
                resolveWith("books-1", null, "books-2").consistency());
    }

    // ---------- result cache and single-flight (STORY-PERF-418) ----------

    @Test
    void identicalRequestIsAnsweredFromTheCacheWithTheSameResult() throws Exception {
        allSourcesAt(FRESH_AT);
        CachedCraftingProfitService service = service();

        var first = service.profit(SCOPE, DiscChoice.all(), settings());
        var second = service.profit(SCOPE, DiscChoice.all(), settings());

        assertEquals(1, profitServices.created.size(), "the second identical request must not recalculate");
        assertEquals(first.data().resultsByRecipeId(), second.data().resultsByRecipeId());
        assertEquals(first.data().visibleRecipes(), second.data().visibleRecipes());
        assertEquals(first.freshness().calculationId(), second.freshness().calculationId());
        assertEquals(first.freshness().provisional(), second.freshness().provisional());
        assertEquals(first.freshness().accountSources(), second.freshness().accountSources());
        assertNotEquals(first.freshness().requestId(), second.freshness().requestId(), "each response is its own request");
    }

    @Test
    void everyFingerprintPartMissesTheCache() throws Exception {
        allSourcesAt(FRESH_AT);
        CachedCraftingProfitService service = service();
        service.profit(SCOPE, DiscChoice.all(), settings());
        int calculations = 1;

        List<CraftingSettings> changedSettings = List.of(
                new CraftingSettings(false, false, 10_000, false, false, false),   // own materials
                new CraftingSettings(true, true, 10_000, false, false, false),     // buying
                new CraftingSettings(true, false, 20_000, false, false, false),    // Max buy
                new CraftingSettings(true, false, 10_000, true, false, false),     // listing sell
                new CraftingSettings(true, false, 10_000, false, true, false),     // listing buy
                new CraftingSettings(true, false, 10_000, false, false, true),     // daily
                new CraftingSettings(true, false, 10_000, false, false, false, true, Set.of(5)),  // set-aside on
                new CraftingSettings(true, false, 10_000, false, false, false, true, Set.of(6)),  // other set-aside ids
                new CraftingSettings(true, false, 10_000, false, false, false, true, Set.of(5),
                        Set.of(), Set.of(), Map.of(7, 3), Map.of(8, 4)),               // quantities
                new CraftingSettings(true, false, 10_000, false, false, false, true, Set.of(5),
                        Set.of(), Set.of(), Map.of(7, 4), Map.of(8, 4)));              // other quantity
        for (CraftingSettings changed : changedSettings) {
            service.profit(SCOPE, DiscChoice.all(), changed);
            assertEquals(++calculations, profitServices.created.size(), "a changed setting must recalculate");
        }
        for (DiscChoice changed : List.of(DiscChoice.disciplineOnly("Artificer"), DiscChoice.disciplineOnly("Chef"),
                DiscChoice.charDiscipline("Chef", 400, "A"), DiscChoice.charDiscipline("Chef", 400, "B"),
                DiscChoice.charDiscipline("Chef", 500, "B"))) {
            service.profit(SCOPE, changed, settings());
            assertEquals(++calculations, profitServices.created.size(), "a changed scope must recalculate");
        }

        generation = 2L;      // an account refresh published a new generation
        service.profit(SCOPE, DiscChoice.all(), settings());
        assertEquals(++calculations, profitServices.created.size(), "a new account generation must recalculate");

        coverage = covered("quotes-b");   // a new price snapshot
        service.profit(SCOPE, DiscChoice.all(), settings());
        assertEquals(++calculations, profitServices.created.size(), "a new price snapshot must recalculate");

        service.profit(AccountScope.of("50000000-0000-0000-0000-000000000006"), DiscChoice.all(), settings());
        assertEquals(++calculations, profitServices.created.size(), "another account must recalculate");
    }

    @Test
    void identicalFollowUpAfterAProvisionalAnswerPricesDepthWithoutPlanningAgain() throws Exception {
        allSourcesAt(FRESH_AT);
        CraftResult loading = RESULT.withOrderBook(craft.OrderBookResult.loading(Set.of(206)));
        profitServices.canned = new CraftingProfitService.ProfitData(
                List.of(RECIPE), List.of(RECIPE), Map.of(RECIPE.recipeId, loading), Map.of(), Map.of());
        CachedCraftingProfitService service = service();
        service.orderBookCoverageReader = ids -> new CalculationFreshness.PriceCoverage(1, 0, 0, 1, null, null, false, "none");
        var provisional = service.profit(SCOPE, DiscChoice.all(), settings());
        assertTrue(provisional.freshness().provisional());

        // The books arrive: the identical request now prices depth from the kept planning stage.
        CraftResult priced = RESULT.withOrderBook(craft.OrderBookResult.loading(Set.of(206)).withBooksVersion("books-1"));
        profitServices.canned = new CraftingProfitService.ProfitData(
                List.of(RECIPE), List.of(RECIPE), Map.of(RECIPE.recipeId, priced), Map.of(), Map.of());
        service.orderBookCoverageReader = ids -> new CalculationFreshness.PriceCoverage(1, 1, 0, 0, null, null, true, "books-1");
        var followUp = service.profit(SCOPE, DiscChoice.all(), settings());

        assertEquals(1, profitServices.fullReloads, "the planning ran once");
        assertEquals(1, profitServices.depthReloads, "the follow-up only priced depth");
        assertEquals("miss", followUp.timings().cache());
        assertEquals(0, followUp.timings().planNanos());
        assertSame(priced, followUp.data().resultsByRecipeId().get(RECIPE.recipeId));

        // A final answer is stored by the ordinary 60 s rules and needs no further work.
        service.profit(SCOPE, DiscChoice.all(), settings());
        assertEquals(1, profitServices.fullReloads);
        assertEquals(1, profitServices.depthReloads);
    }

    @Test
    void aProvisionalAnswerOfAnotherRequestKeepsNoPlanForThisOne() throws Exception {
        allSourcesAt(FRESH_AT);
        CachedCraftingProfitService service = service();
        service.orderBookCoverageReader = ids -> new CalculationFreshness.PriceCoverage(1, 0, 0, 1, null, null, false, "none");
        service.profit(SCOPE, DiscChoice.all(), settings());
        service.profit(AccountScope.of("50000000-0000-0000-0000-000000000006"), DiscChoice.all(), settings());
        assertEquals(2, profitServices.fullReloads, "another account never reuses a plan");
        assertEquals(0, profitServices.depthReloads);
    }

    @Test
    void timingsReportMissThenHitWithoutChangingTheResult() throws Exception {
        allSourcesAt(FRESH_AT);
        CachedCraftingProfitService service = service();

        var miss = service.profit(SCOPE, DiscChoice.all(), settings());
        var hit = service.profit(SCOPE, DiscChoice.all(), settings());

        assertEquals("miss", miss.timings().cache());
        assertEquals("hit", hit.timings().cache());
        assertTrue(miss.timings().loadNanos() >= 0 && miss.timings().planNanos() >= 0);
        assertEquals(0, hit.timings().planNanos(), "a hit plans nothing");
        org.junit.jupiter.api.Assertions.assertSame(miss.data(), hit.data());
    }

    @Test
    void aRefreshedOrderBookMakesTheCachedTableAMiss() throws Exception {
        allSourcesAt(FRESH_AT);
        CraftResult priced = RESULT.withOrderBook(craft.OrderBookResult.loading(Set.of(206)));
        profitServices.canned = new CraftingProfitService.ProfitData(
                List.of(RECIPE), List.of(RECIPE), Map.of(RECIPE.recipeId, priced), Map.of(), Map.of());
        CachedCraftingProfitService service = service();
        service.orderBookCoverageReader = ids -> new CalculationFreshness.PriceCoverage(1, 1, 0, 0, null, null, true, "books-1");

        service.profit(SCOPE, DiscChoice.all(), settings());
        service.profit(SCOPE, DiscChoice.all(), settings());
        assertEquals(1, profitServices.created.size(), "unchanged books are a hit");

        service.orderBookCoverageReader = ids -> new CalculationFreshness.PriceCoverage(1, 1, 0, 0, null, null, true, "books-2");
        var after = service.profit(SCOPE, DiscChoice.all(), settings());
        assertEquals(2, profitServices.created.size(), "a newer book for a priced item must recalculate");

        service.orderBookCoverageReader = ids -> new CalculationFreshness.PriceCoverage(1, 0, 1, 0, null, null, false, "books-2");
        service.profit(SCOPE, DiscChoice.all(), settings());
        assertEquals(3, profitServices.created.size(), "a book gone stale is not reused");
        assertTrue(after.freshness().calculationId() != null);
    }

    @Test
    void provisionalAnswersAreNotCached() throws Exception {
        allSourcesAt(EXPIRED_AT);
        CachedCraftingProfitService service = service();

        var first = service.profit(SCOPE, DiscChoice.all(), settings());
        service.profit(SCOPE, DiscChoice.all(), settings());

        assertTrue(first.freshness().provisional());
        assertEquals(2, profitServices.created.size(), "stale inputs are recalculated every time");
    }

    @Test
    void deletedAccountEntriesAreRemoved() throws Exception {
        allSourcesAt(FRESH_AT);
        CachedCraftingProfitService service = service();
        service.profit(SCOPE, DiscChoice.all(), settings());

        service.forgetAccount(SCOPE);
        service.profit(SCOPE, DiscChoice.all(), settings());

        assertEquals(2, profitServices.created.size());
    }

    @Test
    void identicalConcurrentRequestsShareOneCalculation() throws Exception {
        allSourcesAt(FRESH_AT);
        CachedCraftingProfitService service = service();
        CountDownLatch inCalculation = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        profitServices.onReload = () -> {
            inCalculation.countDown();
            try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        };
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var leader = pool.submit(() -> service.profit(SCOPE, DiscChoice.all(), settings()));
            assertTrue(inCalculation.await(5, TimeUnit.SECONDS));
            var waiter = pool.submit(() -> service.profit(SCOPE, DiscChoice.all(), settings()));
            Thread.sleep(200);   // the waiter reaches the running calculation
            assertFalse(waiter.isDone(), "the identical request waits for the running calculation");
            release.countDown();
            var a = leader.get(5, TimeUnit.SECONDS);
            var b = waiter.get(5, TimeUnit.SECONDS);
            assertEquals(1, profitServices.created.size(), "two identical concurrent requests, one calculation");
            assertTrue(a.data() == b.data(), "the waiter receives the same result");
            assertEquals(a.freshness().calculationId(), b.freshness().calculationId());
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void aFailureIsDeliveredToWaitersAndNotCached() throws Exception {
        allSourcesAt(FRESH_AT);
        CachedCraftingProfitService service = service();
        CountDownLatch inCalculation = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        profitServices.onReload = () -> {
            inCalculation.countDown();
            try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            throw new IllegalStateException("boom");
        };
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var leader = pool.submit(() -> service.profit(SCOPE, DiscChoice.all(), settings()));
            assertTrue(inCalculation.await(5, TimeUnit.SECONDS));
            var waiter = pool.submit(() -> service.profit(SCOPE, DiscChoice.all(), settings()));
            Thread.sleep(200);
            release.countDown();
            for (var call : List.of(leader, waiter)) {
                var failure = org.junit.jupiter.api.Assertions.assertThrows(java.util.concurrent.ExecutionException.class,
                        () -> call.get(5, TimeUnit.SECONDS));
                assertTrue(failure.getCause() instanceof IllegalStateException, String.valueOf(failure.getCause()));
            }
            assertEquals(1, profitServices.created.size());
            profitServices.onReload = null;
            service.profit(SCOPE, DiscChoice.all(), settings());
            assertEquals(2, profitServices.created.size(), "a failure is not cached");
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void aCacheHitReevaluatesFreshnessAtTheCurrentInstant() throws Exception {
        Instant sourceAt = NOW.minus(MAX_AGE).plusSeconds(1);   // 14m59s old
        allSourcesAt(sourceAt);
        Instant[] now = {NOW};
        Clock moving = new Clock() {
            @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return now[0]; }
        };
        CachedCraftingProfitService service = service(moving);

        var first = service.profit(SCOPE, DiscChoice.all(), settings());
        assertFalse(first.freshness().provisional(), "14m59s is still current");
        assertEquals(1, profitServices.created.size());

        now[0] = NOW.plusSeconds(2);   // the same source is now 15m01s old
        var second = service.profit(SCOPE, DiscChoice.all(), settings());

        assertEquals(1, profitServices.created.size(), "the calculated table is reused");
        assertTrue(second.data() == first.data());
        assertTrue(second.freshness().provisional(), "the hit reports the inputs as no longer current");
        assertEquals(NOW.plusSeconds(2), second.freshness().evaluatedAt());
        for (CalculationFreshness.SourceFreshness source : second.freshness().accountSources()) {
            assertEquals(CalculationFreshness.SourceState.STALE, source.state(), source.source());
        }
        var uncached = service(moving);
        var expected = uncached.profit(SCOPE, DiscChoice.all(), settings());
        assertEquals(expected.freshness().provisional(), second.freshness().provisional());
        assertEquals(expected.freshness().failures(), second.freshness().failures());
        assertEquals(expected.freshness().outstandingWork(), second.freshness().outstandingWork());
    }

    // ---------- fixtures ----------

    private CachedCraftingProfitService service() {
        return service(Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private CachedCraftingProfitService service(Clock clock) {
        return new CachedCraftingProfitService(
                new ProfitInputSession.Factory() {
                    @Override public ProfitInputSession open(AccountScope scope) {
                        return ProfitInputSession.detached(scope);
                    }
                },
                profitServices,
                (con, scope, sources) -> {
                    Map<String, AccountSourceStateRepository.SourceState> states = new LinkedHashMap<>();
                    versions.forEach((source, at) -> {
                        if (sources.contains(source)) {
                            states.put(source, new AccountSourceStateRepository.SourceState(source, generation, at));
                        }
                    });
                    return states;
                },
                (con, scope) -> coverage,
                priceRefresh,
                tasks,
                clock,
                MAX_AGE);
    }

    private void allSourcesAt(Instant at) {
        versions.clear();
        for (String source : CalculationInputVersions.REQUIRED_ACCOUNT_SOURCES) versions.put(source, at);
    }

    private static CraftingSettings settings() {
        return new CraftingSettings(true, false, 10_000, false, false, false);
    }

    private static CalculationFreshness.PriceCoverage covered() {
        return covered("quotes-a");
    }

    /** The same aggregate coverage as {@link #covered()}, reading the named set of quotes. */
    private static CalculationFreshness.PriceCoverage covered(String quoteVersion) {
        return new CalculationFreshness.PriceCoverage(
                120, 120, 0, 0, FRESH_AT, FRESH_AT, true, quoteVersion);
    }

    private static CalculationFreshness.PriceCoverage uncovered() {
        return new CalculationFreshness.PriceCoverage(
                120, 10, 100, 10, EXPIRED_AT, FRESH_AT, false, "quotes-uncovered");
    }

    private static <T> T only(List<T> items) {
        assertEquals(1, items.size(), "expected exactly one item, got " + items);
        return items.get(0);
    }

    private static CalculationFreshness.SourceFreshness sourceNamed(
            CachedCraftingProfitService.ProfitOutcome outcome, String source) {
        return outcome.freshness().accountSources().stream()
                .filter(item -> item.source().equals(source))
                .findFirst().orElseThrow();
    }

    /** Hands out one recording calculation service per call, over the session it was given. */
    private final class StubProfitServices
            implements java.util.function.Function<ProfitInputSession, CraftingProfitService> {

        final List<CraftingProfitService> created = new ArrayList<>();
        final List<ProfitInputSession> sessions = new ArrayList<>();
        CraftingProfitService.ProfitData canned = new CraftingProfitService.ProfitData(
                List.of(RECIPE), List.of(RECIPE), Map.of(RECIPE.recipeId, RESULT), Map.of(), Map.of());
        /** The row a detail response recomputes from its own generation. */
        CraftResult cannedRow = RESULT;
        Runnable onReload;
        int fullReloads;
        int depthReloads;

        @Override
        public CraftingProfitService apply(ProfitInputSession session) {
            CraftingProfitService service = new CraftingProfitService(
                    null, null, null, null, null, null, null, session) {
                @Override
                public ProfitData reload(DiscChoice choice, CraftingSettings settings) {
                    if (onReload != null) onReload.run();
                    fullReloads++;
                    return canned;
                }

                @Override
                Planned lastPlanned() {
                    return new Planned(null, null, Map.of(), Set.of(), Map.of());
                }

                @Override
                public ProfitData reloadDepth(Planned planned, CraftingSettings settings) {
                    depthReloads++;
                    return canned;
                }

                @Override
                public CraftingResolutionDetail resolveDetail(int recipeId, DiscChoice choice,
                                                              CraftingSettings settings) {
                    if (onReload != null) onReload.run();
                    return new CraftingResolutionDetail(recipeId,
                            CraftingResolutionDetail.Status.AVAILABLE, RECIPE, cannedRow, null,
                            Map.of(), Map.of());
                }
            };
            created.add(service);
            sessions.add(session);
            return service;
        }
    }

    /**
     * A refresh that genuinely starts and then refuses to finish until the test releases it. This is
     * what makes "the cached result came back before the upstream work completed" an assertion
     * rather than an assumption: the result is checked while this gateway is still inside its call.
     */
    private static class HeldGateway {

        private final CountDownLatch entered = new CountDownLatch(1);
        private final CountDownLatch released = new CountDownLatch(1);
        private volatile boolean holding;

        void hold() {
            holding = true;
        }

        void awaitEntered() throws InterruptedException {
            assertTrue(entered.await(5, TimeUnit.SECONDS), "the refresh never started");
        }

        boolean stillInFlight() {
            return released.getCount() == 1;
        }

        void release() {
            released.countDown();
        }

        void block() throws InterruptedException {
            if (!holding) return;
            entered.countDown();
            assertTrue(released.await(5, TimeUnit.SECONDS), "the refresh was never released");
        }
    }

    private static final class HeldPriceGateway extends TradingPostPriceRefreshGateway {

        private final HeldGateway held = new HeldGateway();

        void hold() { held.hold(); }
        void awaitEntered() throws InterruptedException { held.awaitEntered(); }
        boolean stillInFlight() { return held.stillInFlight(); }
        void release() { held.release(); }

        @Override public void syncTpPricesForProfit() throws Exception { held.block(); }
        @Override public void syncTpPricesForProfit(AccountScope scope) throws Exception { held.block(); }
    }
}
