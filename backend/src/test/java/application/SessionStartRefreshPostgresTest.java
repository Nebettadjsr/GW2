package application;

import application.SessionStartRefresh.Visitor;
import application.access.AccountAccessService;
import application.access.AccountSessions;
import domain.access.AccountGrant;
import domain.access.AccountProof;
import domain.access.InvalidCredentialException;
import model.AccountScope;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import repo.AccountRegistryRepository;
import repo.AccountSourceStateRepository;
import repo.AccountSyncStateRepository;
import repo.EnvConfig;
import sync.AccountRefreshGateway;
import web.BackgroundTaskServiceTasks;
import web.task.BackgroundTaskService;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * STORY-CRAFT-461: the new/returning decision reads real {@code account_source_state} rows and the
 * automatic refresh goes through the real scoped coordinator, in a disposable schema (never public).
 * The upstream fetch blocks on a latch so a started refresh stays running while the test looks at it.
 */
class SessionStartRefreshPostgresTest {

    private static final Instant NOW = Instant.parse("2026-12-12T12:00:00Z");
    private static final Duration MAX_AGE = Duration.ofMinutes(15);
    private static final List<String> SOURCES = List.of(AccountSyncStateRepository.BANK,
            AccountSyncStateRepository.MATERIALS, AccountSyncStateRepository.RECIPES,
            AccountSyncStateRepository.LUCK, AccountSyncStateRepository.CHARACTERS,
            AccountSyncStateRepository.WALLET);
    private static final Set<AccountGrant> ALL = Set.of(AccountGrant.values());

    private final String schema = "test_session_start_" + UUID.randomUUID().toString().replace("-", "");
    private final String account = UUID.randomUUID().toString();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final AccountSessions sessions = new AccountSessions(clock, 16);
    private final BackgroundTaskService service = new BackgroundTaskService();
    private final CountDownLatch release = new CountDownLatch(1);
    private final AccountSourceStateRepository stateRepo = new AccountSourceStateRepository();
    private Connection admin;
    private SessionStartRefresh start;
    private ScopedAccountRefreshCoordinator coordinator;

    @BeforeEach
    void setUp() throws Exception {
        admin = DriverManager.getConnection(EnvConfig.require("DATABASE_URL"),
                EnvConfig.require("DATABASE_USER"), EnvConfig.require("DATABASE_PASSWORD"));
        try (Statement s = admin.createStatement()) {
            s.execute("CREATE SCHEMA " + schema);
        }
        Flyway.configure().dataSource(EnvConfig.require("DATABASE_URL"), EnvConfig.require("DATABASE_USER"),
                        EnvConfig.require("DATABASE_PASSWORD"))
                .schemas(schema).defaultSchema(schema).locations("classpath:db/migration").load().migrate();
        admin.setSchema(schema);
        coordinator = coordinatorOver(new BackgroundTaskServiceTasks(service));
        start = new SessionStartRefresh(coordinator, this::read, MAX_AGE, clock);
    }

    @AfterEach
    void tearDown() throws Exception {
        release.countDown();
        service.close();
        try (Statement s = admin.createStatement()) {
            s.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        } finally {
            admin.close();
        }
    }

    private ScopedAccountRefreshCoordinator coordinatorOver(BackgroundTasks tasks) {
        return new ScopedAccountRefreshCoordinator(new AccountRefreshService(new AccountRefreshGateway()), tasks,
                new AccountAccessService(key -> { throw new InvalidCredentialException("offline"); }, sessions),
                key -> url -> {
                    release.await();
                    throw new IllegalStateException("offline");
                });
    }

    private java.util.Map<String, AccountSourceStateRepository.SourceState> read(AccountScope scope,
                                                                                  Set<String> sources)
            throws DataStoreException {
        try {
            return stateRepo.readAll(admin, scope, sources);
        } catch (java.sql.SQLException e) {
            throw new DataStoreException("read", e);
        }
    }

    private AccountSessions.Issued session(Set<AccountGrant> grants) {
        return sessions.establish(new AccountProof(account, grants, Set.of(), null));
    }

    private void saved(Duration age, String... sources) throws Exception {
        new AccountRegistryRepository().register(admin, AccountScope.of(account));
        for (String source : sources) mark(source, NOW.minus(age));
    }

    private void mark(String source, Instant completedAt) throws Exception {
        try (var ps = admin.prepareStatement(
                "INSERT INTO account_source_state (account_id, source, generation, completed_at) VALUES (?, ?, 1, ?) "
                        + "ON CONFLICT (account_id, source) DO UPDATE SET completed_at = EXCLUDED.completed_at")) {
            ps.setObject(1, UUID.fromString(account));
            ps.setString(2, source);
            ps.setObject(3, java.sql.Timestamp.from(completedAt));
            ps.executeUpdate();
        }
    }

    @Test
    void anUnknownAccountIsNewAndStartsARefresh() {
        var result = start.start(session(ALL), "key");

        assertEquals(Visitor.NEW, result.visitor());
        assertNotNull(result.refreshTaskId());
    }

    @Test
    void everyPermittedSourceFreshIsReturningFreshAndStartsNothing() throws Exception {
        saved(Duration.ofMinutes(1), SOURCES.toArray(String[]::new));

        var result = start.start(session(ALL), "key");

        assertEquals(Visitor.RETURNING_FRESH, result.visitor());
        assertNull(result.refreshTaskId());
    }

    @Test
    void oneSourceOlderThanMaxAgeIsReturningStaleAndStartsARefresh() throws Exception {
        saved(Duration.ofMinutes(1), SOURCES.subList(1, SOURCES.size()).toArray(String[]::new));
        mark(AccountSyncStateRepository.BANK, NOW.minus(MAX_AGE).minusSeconds(1));

        var result = start.start(session(ALL), "key");

        assertEquals(Visitor.RETURNING_STALE, result.visitor());
        assertNotNull(result.refreshTaskId());
    }

    @Test
    void anAccountAfterDeleteCachedDataIsNewAgain() throws Exception {
        saved(Duration.ofMinutes(1), SOURCES.toArray(String[]::new));
        try (Statement s = admin.createStatement()) {
            s.execute("DELETE FROM account_registry");
        }

        assertEquals(Visitor.NEW, start.start(session(ALL), "key").visitor());
    }

    @Test
    void aStartWhileARefreshRunsJoinsItInsteadOfSubmittingASecondOne() {
        String first = start.start(session(ALL), "key").refreshTaskId();
        var second = start.start(session(ALL), "key");

        assertEquals(Visitor.NEW, second.visitor());
        assertEquals(first, second.refreshTaskId());
    }

    @Test
    void aKeyWithoutInventoriesSubmitsOnlyThePermittedSources() {
        var issued = session(Set.of(AccountGrant.ACCOUNT, AccountGrant.UNLOCKS));
        var result = start.start(issued, "key");

        Set<String> sources = coordinator.observe(issued.context(), result.refreshTaskId()).orElseThrow().sources();
        assertTrue(sources.contains(AccountSyncStateRepository.RECIPES));
        assertFalse(sources.contains(AccountSyncStateRepository.BANK));
        assertFalse(sources.contains(AccountSyncStateRepository.MATERIALS));
    }

    @Test
    void aStaleStartRightAfterAnotherSessionStartDoesNotRefreshAgain() throws Exception {
        saved(Duration.ofMinutes(20), SOURCES.toArray(String[]::new));

        var first = start.start(session(ALL), "key");
        var second = start.start(session(ALL), "key");

        assertNotNull(first.refreshTaskId());
        assertEquals(Visitor.RETURNING_STALE, second.visitor());
        // Throttled: no second task is submitted, the running one is joined.
        assertEquals(first.refreshTaskId(), second.refreshTaskId());
    }

    @Test
    void aNarrowKeyDoesNotGetATaskIdItCannotObserve() {
        assertNotNull(start.start(session(ALL), "key").refreshTaskId());

        var narrow = start.start(session(Set.of(AccountGrant.ACCOUNT, AccountGrant.UNLOCKS)), "key");

        assertEquals(Visitor.NEW, narrow.visitor());
        assertNull(narrow.refreshTaskId());
    }

    @Test
    void aFreshStartIsRecordedSoALaterStaleStartIsThrottled() throws Exception {
        saved(Duration.ofMinutes(1), SOURCES.toArray(String[]::new));
        assertEquals(Visitor.RETURNING_FRESH, start.start(session(ALL), "key").visitor());
        mark(AccountSyncStateRepository.BANK, NOW.minus(MAX_AGE).minusSeconds(1));

        var second = start.start(session(ALL), "key");

        assertEquals(Visitor.RETURNING_STALE, second.visitor());
        assertNull(second.refreshTaskId());
    }

    @Test
    void aFailingSubmissionStillAnswersWithTheVisitorAndNoTask() {
        BackgroundTasks failing = (BackgroundTasks) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {BackgroundTasks.class}, (proxy, method, args) -> {
                    throw new IllegalStateException("secret-key-material");
                });
        var broken = new SessionStartRefresh(coordinatorOver(failing), this::read, MAX_AGE, clock);

        var result = broken.start(session(ALL), "key");

        assertEquals(Visitor.NEW, result.visitor());
        assertNull(result.refreshTaskId());
    }

    @Test
    void anUnreadableStateGivesNoVisitorAndNoTask() {
        var unreadable = new SessionStartRefresh(coordinator, (scope, sources) -> {
            throw new DataStoreException("down", null);
        }, MAX_AGE, clock);

        assertEquals(SessionStartRefresh.Start.NONE, unreadable.start(session(ALL), "key"));
    }
}
