package web;

import application.AccountRefreshService;
import application.BackgroundTasks;
import application.BankContentsService;
import application.CachedCraftingProfitService;
import application.CalculationInputVersions;
import application.CharacterSelectionService;
import application.CraftingDiscoveryService;
import application.CraftingProfitService;
import application.ProfitInputSession;
import application.TradingPostRefreshCoordinator;
import application.AccountLuckService;
import application.ScopedAccountRefreshCoordinator;
import application.GlobalDataRefreshService;
import application.MaterialStorageService;
import application.ItemReadService;
import application.TradingPostPriceRefreshService;
import application.TradingPostPriceCacheStatusService;
import application.access.AccountAccessService;
import domain.access.AccountProofPort;
import application.access.AccountSessions;
import application.icons.IconDelivery;
import infra.access.FixtureAccountProofAdapter;
import infra.access.Gw2AccountProofAdapter;
import infra.icons.FilesystemIconStore;
import infra.icons.HttpIconImageFetcher;
import infra.icons.IconAcquisition;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;
import repo.AppConfig;
import repo.CraftingGraphCache;
import repo.ItemIconMetadataRepository;
import repo.ItemRepository;
import repo.RecipeRepository;
import web.access.AccountAccessHttp;
import web.task.BackgroundTaskService;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.function.Supplier;

/**
 * Spring Boot entry point and composition root of the backend HTTP API (STORY-API-001, UD-006).
 *
 * <p>{@link #main} validates or applies the versioned database schema before the Spring context
 * exists; the bean methods then wire the shared application services, coordinators, task facility,
 * access/session stores and icon delivery that the HTTP controllers use. Services that keep per-call
 * state are supplied per request instead of as shared beans.
 *
 * <p>Run with {@code ./mvnw spring-boot:run}. The port comes from configuration
 * ({@code GW2_API_PORT}, see {@code application.properties}), never from a hard-coded value.
 */
@SpringBootApplication
@EnableScheduling
public class Gw2ApiApplication {

    public static void main(String[] args) {
        // The startup schema gate runs before the Spring context exists, so no repository, task or
        // scheduler can reach the database before the versioned chain is validated or applied, and
        // the process stops here when it cannot be (STORY-INFRA-004; docs/ARCHITECTURE.md, Schema lifecycle).
        infra.db.SchemaInitializer.initializeRuntimeDatabase();

        SpringApplication.run(Gw2ApiApplication.class, args);
    }

    /** Adapts the shared task facility to the application layer's refresh-admission port. */
    @Bean
    public BackgroundTasks backgroundTasks(BackgroundTaskService tasks) {
        return new BackgroundTaskServiceTasks(tasks);
    }

    /**
     * The account-keyed refresh coordinator the HTTP routes admit through (STORY-API-011). Its only
     * credential is the transient key admitted with a run: the fetcher factory binds that key to
     * every upstream GET and never consults the deployment key.
     */
    @Bean
    public ScopedAccountRefreshCoordinator scopedAccountRefreshCoordinator(
            AccountRefreshService refresh, BackgroundTasks tasks, AccountAccessService access) {
        return new ScopedAccountRefreshCoordinator(refresh, tasks, access,
                key -> url -> api.Gw2ApiClient.getAuth(url, key));
    }

    @Bean
    public application.AccountDataDeletionService accountDataDeletionService(
            AccountAccessService access, ScopedAccountRefreshCoordinator coordinator,
            CachedCraftingProfitService profitService, application.FeedbackTicketService feedback) {
        return new application.AccountDataDeletionService(access, coordinator)
                .withImageCleanup(feedback::removeFiles)
                .withAfterDelete(profitService::forgetAccount);
    }

    @Bean
    public application.FeedbackTicketService feedbackTicketService(
            infra.feedback.FilesystemScreenshotStore screenshots,
            @Value("${gw2.feedback.image-storage-cap-bytes}") long storageCapBytes) {
        return new application.FeedbackTicketService(Clock.systemUTC(), screenshots, storageCapBytes);
    }

    /** The feedback screenshot volume; touches no disk until the first upload. */
    @Bean
    public infra.feedback.FilesystemScreenshotStore screenshotStore(@Value("${gw2.feedback.image-dir}") String dir) {
        return new infra.feedback.FilesystemScreenshotStore(Path.of(dir));
    }

    /** Production reader behind the System Status own-account projection; connects only when called. */
    @Bean
    public SystemStatusApiController.AccountStateReader accountStateReader() {
        return (scope, sources) -> {
            try (java.sql.Connection con = repo.Db.open()) {
                repo.ManagedSchema.requireManagedAccountSchema(con, "account status");
                return new repo.AccountSourceStateRepository().readAll(con, scope, sources);
            }
        };
    }

    /** New-or-returning decision and the automatic first refresh at session start. */
    @Bean
    public application.SessionStartRefresh sessionStartRefresh(
            ScopedAccountRefreshCoordinator coordinator, SystemStatusApiController.AccountStateReader reader,
            @Value("${gw2.account-data.max-age-ms:900000}") long accountMaxAgeMs) {
        return new application.SessionStartRefresh(coordinator, (scope, sources) -> {
            try {
                return reader.read(scope, sources);
            } catch (java.sql.SQLException e) {
                throw new application.DataStoreException("saved account state unavailable", e);
            }
        },
                java.time.Duration.ofMillis(accountMaxAgeMs), java.time.Clock.systemUTC());
    }

    /** Own-account saved-data counts; reuses the configured account freshness limit. */
    @Bean
    public application.AccountOverviewService accountOverviewService(
            @Value("${gw2.account-data.max-age-ms:900000}") long accountMaxAgeMs) {
        return new application.AccountOverviewService(repo.Db::open, new repo.AccountOverviewRepository(),
                java.time.Clock.systemUTC(), java.time.Duration.ofMillis(accountMaxAgeMs));
    }

    /** Owner-only aggregates; connects only when the authorized details route calls it. */
    @Bean
    public application.OwnerCatalogSummaryService ownerCatalogSummaryService() {
        return new application.OwnerCatalogSummaryService(repo.Db::open, new repo.SharedDataSummaryRepository(),
                java.time.Clock.systemUTC());
    }

    /** Shared Trading Post demand coordination, deliberately separate from the account one. */
    @Bean
    public TradingPostRefreshCoordinator tradingPostRefreshCoordinator(
            TradingPostPriceRefreshService refresh, BackgroundTasks tasks) {
        return new TradingPostRefreshCoordinator(refresh, tasks);
    }

    /**
     * Crafting Profit's cached-result use case (docs/ARCHITECTURE.md, Calculation, detail and search boundaries), shared rather than
     * per-request: it holds no per-call state, and the coordinators it uses must be the shared ones
     * for their admission rules to mean anything. The per-request state stays where it was — each
     * call builds its own {@link CraftingProfitService} over its own captured session, which is what
     * keeps concurrent calculations from observing each other.
     *
     * <p>Constructing it opens nothing: a session is opened inside a call and closed before it
     * returns, so this bean costs no database connection at startup.
     */
    @Bean
    public CachedCraftingProfitService cachedCraftingProfitService(
            CraftingGraphCache graphCache,
            TradingPostRefreshCoordinator tradingPostRefreshCoordinator,
            ScopedAccountRefreshCoordinator scopedAccountRefreshCoordinator,
            BackgroundTasks tasks,
            @Value("${gw2.account-data.max-age-ms:900000}") long accountMaxAgeMs,
            @Value("${crafting.planner.candidate-b-skip:shadow}") String candidateBSkip) {
        craft.CandidateBSkip skipMode = craft.CandidateBSkip.parse(candidateBSkip);
        return new CachedCraftingProfitService(
                ProfitInputSession::open,
                session -> new CraftingProfitService(graphCache, session).withOrderBooks(repo.tp.OrderBookRepository::load)
                        .withCandidateBSkip(skipMode),
                new CalculationInputVersions.DatabaseAccountSourceStateReader(),
                new CalculationInputVersions.DatabasePriceCoverageReader(),
                tradingPostRefreshCoordinator,
                tasks,
                Clock.systemUTC(),
                Duration.ofMillis(accountMaxAgeMs)).withScopedRefresh(scopedAccountRefreshCoordinator)
                .withCharacterRoster(scope -> application.DataStoreException.translate(
                        () -> new repo.CharacterRepository().loadPublishedCharacterNames(scope)));
    }

    /**
     * Supplies a fresh {@link CraftingDiscoveryService} per request, for the same reason
     * (STORY-API-002). Discovery additionally keeps its previous reload's lookup state when a
     * reload finds nothing to discover, so a shared instance could answer an empty request with an
     * earlier one's data.
     */
    @Bean
    public Supplier<CraftingDiscoveryService> craftingDiscoveryServiceFactory(
            CraftingGraphCache graphCache,
            @Value("${gw2.account-data.max-age-ms:900000}") long accountMaxAgeMs) {
        return () -> new CraftingDiscoveryService(graphCache)
                .withFreshness(Clock.systemUTC(), Duration.ofMillis(accountMaxAgeMs));
    }

    /** Shared immutable catalog snapshot for calculations, ingredient search and refresh invalidation. */
    @Bean
    public CraftingGraphCache craftingGraphCache() {
        return new CraftingGraphCache(new RecipeRepository(), new ItemRepository());
    }

    /**
     * The one background-task facility the synchronization triggers share (STORY-API-003). Shared
     * deliberately: its admission rule is what stops two account syncs from overlapping, which a
     * per-request instance could not do. Spring closes it on shutdown, since it is
     * {@link AutoCloseable}.
     */
    @Bean
    public BackgroundTaskService backgroundTaskService() {
        return new BackgroundTaskService();
    }

    /**
     * The account-refresh use case, as one shared instance rather than a per-request factory.
     *
     * <p>The reason the calculation services need a factory does not apply here: {@link
     * AccountRefreshService} keeps no per-call state, holding only its {@code sync.AccountRefreshGateway}
     * collaborator. Overlapping account syncs are excluded by the scoped coordinator's admission rule.
     */
    @Bean
    public AccountRefreshService accountRefreshService() {
        return new AccountRefreshService();
    }

    /**
     * The global-data-refresh use case (STORY-API-004), shared for the same reason as
     * {@link #accountRefreshService()}: it keeps no per-call state, holding only its
     * {@code sync.GlobalDataRefreshGateway} and {@code application.CraftingGraphRebuildService}
     * collaborators. Overlapping global syncs are excluded by the task facility's admission rule.
     *
     * <p>Constructing it opens nothing — the gateway wraps static sync utilities and the rebuild
     * service holds a {@code repo.CraftingGraphCache} that connects only when it runs — so this bean
     * costs no database connection at startup.
     */
    @Bean
    public GlobalDataRefreshService globalDataRefreshService(CraftingGraphCache graphCache) {
        return new GlobalDataRefreshService(graphCache);
    }

    /** Owner full-catalog operations (STORY-STATUS-004); opens no connection until a task runs. */
    @Bean
    public application.FullCatalogAdministrationService fullCatalogAdministrationService(CraftingGraphCache graphCache) {
        return new application.FullCatalogAdministrationService(graphCache);
    }

    /** Owner API compatibility check (STORY-OPS-008); calls ArenaNet only when an owner starts a check. */
    @Bean
    public application.ApiCompatibilityService apiCompatibilityService(BackgroundTaskService tasks) {
        return new application.ApiCompatibilityService(new BackgroundTaskServiceTasks(tasks), api.ApiCompatibilityChecker::live, java.time.Clock.systemUTC());
    }

    /**
     * The Trading Post price-refresh use case (STORY-API-005), shared for the same reason as the two
     * above: it keeps no per-call state, holding only its {@code sync.TradingPostPriceRefreshGateway}
     * collaborator, so its two variants have no state for concurrent callers to observe. Overlapping
     * refreshes of the <em>same</em> variant are excluded by the task facility's admission rule.
     *
     * <p>Constructing it opens nothing — the gateway wraps static {@code sync.TpSync} utilities that
     * connect only when a refresh runs — so this bean costs no database connection at startup.
     */
    @Bean
    public TradingPostPriceRefreshService tradingPostPriceRefreshService() {
        return new TradingPostPriceRefreshService();
    }

    @Bean
    public TradingPostPriceCacheStatusService tradingPostPriceCacheStatusService() {
        return new TradingPostPriceCacheStatusService();
    }

    /**
     * The crafting selector read (STORY-API-006), shared rather than per-request: it keeps no
     * per-call state, holding only its {@code repo.CharacterRepository} collaborator, so there is no
     * reload result for two callers to observe. The repository opens its connection inside the call,
     * so this bean costs no database connection at startup.
     */
    @Bean
    public CharacterSelectionService characterSelectionService() {
        return new CharacterSelectionService();
    }

    /**
     * The account-bank read (STORY-API-007), shared for the same reason as
     * {@link #characterSelectionService()}: it keeps no per-call state, holding only its
     * {@code repo.BankRepository} collaborator, which opens its connection inside the call — so this
     * bean costs no database connection at startup and two callers share no read result.
     */
    @Bean
    public BankContentsService bankContentsService() {
        return new BankContentsService();
    }

    /**
     * The material-storage read (STORY-API-007), shared for the same reason: it keeps no per-call
     * state, holding only its {@code repo.MaterialStorageRepository} collaborator, and its grouping
     * is computed from the rows of the call that asked for it.
     */
    @Bean
    public MaterialStorageService materialStorageService() {
        return new MaterialStorageService();
    }

    /** Scoped Luck read; the progression is global, the stored consumed Luck is the account's. */
    @Bean
    public AccountLuckService accountLuckService() {
        return new AccountLuckService();
    }

    @Bean
    public ItemReadService itemReadService() {
        return new ItemReadService();
    }

    /** Account-free read of the shared order-book store; demands refreshes through the ten-minute mechanism. */
    @Bean
    public application.ItemOrderBookService itemOrderBookService(TradingPostRefreshCoordinator coordinator) {
        return new application.ItemOrderBookService(coordinator);
    }

    /**
     * Upstream validation of a caller-supplied GW2 key (STORY-API-010; docs/ARCHITECTURE.md, Account access, credentials and deletion).
     *
     * <p>The live adapter is the default. {@code gw2.account-access.test-fixtures} replaces it with
     * the offline fixture adapter so the HTTP access contract can be verified without sending a
     * credential to ArenaNet; it is never set in a deployment, and its fixtures live in test
     * resources.
     */
    @Bean
    public AccountProofPort accountProofPort(
            @Value("${gw2.account-access.test-fixtures:false}") boolean useFixtures) {
        return useFixtures
                ? new FixtureAccountProofAdapter(Clock.systemUTC())
                : new Gw2AccountProofAdapter();
    }

    /**
     * The one process-local session store. Shared deliberately: a per-request instance would issue
     * sessions nothing could resolve, and the bound on retained sessions only means something while
     * one instance holds them all. Restart loses them, which the contract requires - proof again.
     */
    @Bean
    public AccountSessions accountSessions(
            @Value("${gw2.account-access.session-capacity:500}") int capacity) {
        return new AccountSessions(Clock.systemUTC(), capacity);
    }

    @Bean
    public AccountAccessService accountAccessService(AccountProofPort proof, AccountSessions sessions) {
        return new AccountAccessService(proof, sessions);
    }

    /** Source-state handling for the keyless account reads (STORY-API-011). */
    @Bean
    public application.ScopedSourceGate scopedSourceGate(
            @Value("${gw2.account-data.max-age-ms:900000}") long accountMaxAgeMs) {
        return application.ScopedSourceGate.database(Clock.systemUTC(), Duration.ofMillis(accountMaxAgeMs));
    }

    /** Account-scoped Characters roster/detail reads over stored rows only (STORY-CHAR-001). */
    @Bean
    public application.CharacterRosterService characterRosterService(
            application.ScopedSourceGate gate, ScopedAccountRefreshCoordinator coordinator) {
        return new application.CharacterRosterService(gate, coordinator, new repo.CharacterRepository());
    }

    /** Selected-character saved equipment tabs over stored rows only (STORY-CHAR-005). */
    @Bean
    public application.CharacterEquipmentTabsService characterEquipmentTabsService(
            ScopedAccountRefreshCoordinator coordinator,
            @Value("${gw2.account-data.max-age-ms:900000}") long accountMaxAgeMs) {
        return new application.CharacterEquipmentTabsService(coordinator, new repo.CharacterEquipmentTabsRepository(),
                Clock.systemUTC(), Duration.ofMillis(accountMaxAgeMs));
    }

    /** Selected-character saved build tabs over stored rows only (STORY-CHAR-007). */
    @Bean
    public application.CharacterBuildTabsService characterBuildTabsService(
            ScopedAccountRefreshCoordinator coordinator,
            @Value("${gw2.account-data.max-age-ms:900000}") long accountMaxAgeMs) {
        return new application.CharacterBuildTabsService(coordinator, new repo.CharacterBuildTabsRepository(),
                Clock.systemUTC(), Duration.ofMillis(accountMaxAgeMs));
    }

    /** Selected-character bag layout over stored rows only (STORY-CHAR-006). */
    @Bean
    public application.CharacterInventoryLayoutService characterInventoryLayoutService(
            ScopedAccountRefreshCoordinator coordinator,
            @Value("${gw2.account-data.max-age-ms:900000}") long accountMaxAgeMs) {
        return new application.CharacterInventoryLayoutService(coordinator,
                new repo.CharacterInventoryLayoutRepository(), Clock.systemUTC(), Duration.ofMillis(accountMaxAgeMs));
    }

    /** Bounded sparse UTC daily activity files (STORY-OPS-003) under {@code OPS_HISTORY_DIR}. */
    @Bean
    public application.ops.OperationalHistoryService operationalHistoryService(
            @Value("${gw2.ops.history-dir}") String directory, tools.jackson.databind.ObjectMapper mapper) {
        Clock clock = Clock.systemUTC();
        var store = new infra.ops.SparseActivityStore(Path.of(directory), clock);
        return new application.ops.OperationalHistoryService(clock,
                new application.ops.ForegroundActivityTracker(clock), store, store);
    }

    @Bean
    public application.ops.DatabaseSizeService databaseSizeService() {
        return new application.ops.DatabaseSizeService(new repo.DatabaseSizeRepository(repo.Db::open), Clock.systemUTC());
    }

    @Bean
    public application.ops.OwnerOperationsService ownerOperationsService(
            AccountAccessService access, application.access.OwnerPolicy policy,
            application.ops.OperationalHistoryService history, application.ops.DatabaseSizeService databaseSize) {
        return new application.ops.OwnerOperationsService(access, policy, history, databaseSize, Clock.systemUTC());
    }

    @Bean
    public org.springframework.boot.web.servlet.FilterRegistrationBean<OperationalObservationFilter>
            operationalObservationFilter(application.ops.OperationalHistoryService history) {
        var registration = new org.springframework.boot.web.servlet.FilterRegistrationBean<>(
                new OperationalObservationFilter(history));
        registration.addUrlPatterns("/api/*");
        registration.setOrder(org.springframework.core.Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    /** Optional owner identity; malformed nonblank configuration fails startup clearly. */
    @Bean
    public application.access.OwnerPolicy ownerPolicy(@Value("${gw2.owner.account-guid:}") String ownerGuid) {
        return new application.access.OwnerPolicy(ownerGuid);
    }

    @Bean
    public web.access.OwnerAccess ownerAccess(AccountAccessService access, application.access.OwnerPolicy policy) {
        return new web.access.OwnerAccess(access, policy);
    }

    /** The transport rules the session routes and the account guard must apply identically. */
    @Bean
    public AccountAccessHttp accountAccessHttp(
            @Value("${gw2.account-access.allowed-origins:}") String allowedOrigins) {
        return new AccountAccessHttp(allowedOrigins);
    }

    /**
     * The icon-delivery boundary (STORY-API-009; docs/ARCHITECTURE.md, Runtime and source boundaries) over the persistent
     * filesystem cache at {@code ICON_CACHE_DIR} and the upstream image adapter.
     *
     * <p>Shared on purpose, unlike the calculation services: the in-process miss coordination is the
     * whole point of {@link IconAcquisition} - its download bound, its waiting bound, its per-key
     * coalescing and its short failure suppression only hold while one instance serves every request.
     * The store instance is shared with it so both sides of a miss use the same root and the same
     * publication protocol.
     *
     * <p>Constructing it touches no disk and opens no connection: the store creates its directory when
     * something is first published, and the metadata repository connects inside the call.
     */
    @Bean
    public IconDelivery iconDelivery() {
        FilesystemIconStore store = new FilesystemIconStore(Path.of(AppConfig.ICON_CACHE_DIR));
        return new IconDelivery(
                new ItemIconMetadataRepository(),
                store,
                new IconAcquisition(store, new HttpIconImageFetcher()),
                new repo.BuildMetadataRepository());
    }
}
