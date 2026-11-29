package application;

import model.AccountScope;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import repo.Db;
import repo.EnvConfig;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Issue #372: Discovery tracks the optional WALLET source only with wallet authority, using the real service
 * and real source-state markers in an isolated schema. Unpublished stays an explicit, non-blocking unknown,
 * an expired publication is stale, and without authority WALLET is never queried or requested.
 */
class CraftingDiscoveryWalletInputStateTest {

    private static final String A = "10000000-0000-0000-0000-00000000000a";
    private static final Instant NOW = Instant.parse("2026-11-19T12:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private final String schema = "test_disc_wallet_" + UUID.randomUUID().toString().replace("-", "");
    private Connection admin;
    private String previous;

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
        try (Statement s = admin.createStatement()) {
            s.execute("INSERT INTO account_registry (account_id) VALUES ('" + A + "')");
        }
        for (String source : CraftingDiscoveryService.SOURCES) marker(source, NOW.minusSeconds(60));
        previous = System.getProperty(Db.TEST_SCHEMA_PROPERTY);
        System.setProperty(Db.TEST_SCHEMA_PROPERTY, schema);
    }

    @AfterEach
    void tearDown() throws Exception {
        if (previous == null) System.clearProperty(Db.TEST_SCHEMA_PROPERTY);
        else System.setProperty(Db.TEST_SCHEMA_PROPERTY, previous);
        try (Statement s = admin.createStatement()) {
            s.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        } finally {
            admin.close();
        }
    }

    private void marker(String source, Instant at) throws Exception {
        try (Statement s = admin.createStatement()) {
            s.execute("INSERT INTO account_source_state (account_id, source, generation, completed_at) VALUES ('"
                    + A + "', '" + source + "', 1, '" + at + "')");
        }
    }

    private static final craft.Recipe ITEM_ONLY = new craft.Recipe(1, 100, 1, 0, "Artificer", java.util.List.of());
    private static final craft.Recipe CURRENCY = craft.Recipe.vendor(-5, 200, 1,
            java.util.List.of(new craft.CurrencyRequirement(1, 10)), 0);

    private static repo.CraftingGraphCache graph(craft.Recipe... recipes) {
        return new repo.CraftingGraphCache(null) {
            @Override public craft.CraftingGraph load() { return new craft.CraftingGraph(java.util.List.of(recipes)); }
        };
    }

    /** The graph reaches a currency requirement, so an authorized wallet is tracked (the pre-#376 fixture). */
    private CraftingDiscoveryService service(boolean wallet) {
        return service(wallet, ITEM_ONLY, CURRENCY);
    }

    private CraftingDiscoveryService service(boolean wallet, craft.Recipe... recipes) {
        return new CraftingDiscoveryService(null, null, graph(recipes), null, (scope, clock) -> null)
                .withFreshness(CLOCK, Duration.ofHours(1)).forScope(AccountScope.of(A), wallet);
    }

    @Test
    void authorizedUnpublishedWalletIsRequestedButNeverPendingOrBlocking() throws Exception {
        var state = service(true).inputState();
        assertTrue(state.missing().isEmpty(), "item-only inputs stay usable");
        assertEquals(Set.of("WALLET"), state.optionalUnpublished());
        assertEquals(Set.of("WALLET"), state.needingRefresh());
    }

    @Test
    void authorizedStaleWalletIsIdentifiedForRefresh() throws Exception {
        marker("WALLET", NOW.minus(Duration.ofHours(3)));
        var state = service(true).inputState();
        assertEquals(Set.of("WALLET"), state.stale());
        assertTrue(state.missing().isEmpty());
        assertTrue(state.optionalUnpublished().isEmpty());
    }

    @Test
    void authorizedFreshWalletNeedsNothing() throws Exception {
        marker("WALLET", NOW.minusSeconds(30));
        assertTrue(service(true).inputState().needingRefresh().isEmpty());
    }

    @Test
    void withoutAuthorityWalletIsNeverTrackedWhateverItsMarker() throws Exception {
        assertTrue(service(false).inputState().needingRefresh().isEmpty(), "unpublished wallet not requested");
        marker("WALLET", NOW.minus(Duration.ofHours(3)));
        var state = service(false).inputState();
        assertFalse(state.stale().contains("WALLET"));
        assertTrue(state.needingRefresh().isEmpty());
        assertFalse(CraftingDiscoveryService.SOURCES.contains("WALLET"), "never a mandatory source");
    }

    @Test
    void anItemOnlyGraphNeverTracksOrDemandsTheWalletEvenWhenAuthorized() throws Exception {
        assertTrue(service(true, ITEM_ONLY).inputState().needingRefresh().isEmpty(), "unpublished wallet not requested");
        marker("WALLET", NOW.minus(Duration.ofHours(3)));
        var state = service(true, ITEM_ONLY).inputState();
        assertFalse(state.stale().contains("WALLET"), "an expired wallet is irrelevant to item-only results");
        assertTrue(state.needingRefresh().isEmpty());
    }

    @Test
    void aCurrencyRequirementOnlyReachedThroughNestedRecipesStillTracksTheWallet() throws Exception {
        var nestedParent = new craft.Recipe(2, 300, 1, 0, "Artificer",
                java.util.List.of(new craft.Ingredient(200, 1)));
        assertEquals(Set.of("WALLET"), service(true, nestedParent, CURRENCY).inputState().needingRefresh());
    }

    @Test
    void missingRequiredSourceStillPendsIndependentlyOfWallet() throws Exception {
        try (Statement s = admin.createStatement()) {
            s.execute("DELETE FROM account_source_state WHERE source = 'BANK'");
        }
        var state = service(true).inputState();
        assertEquals(Set.of("BANK"), state.missing());
        assertEquals(Set.of("WALLET"), state.optionalUnpublished());
    }
}
