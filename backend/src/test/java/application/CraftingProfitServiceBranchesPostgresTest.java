package application;

import craft.CraftingGraph;
import craft.CraftingPlanner;
import craft.CraftingSettings;
import craft.CurrencyRequirement;
import craft.Ingredient;
import craft.PriceQuote;
import craft.Recipe;
import model.AccountScope;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import repo.CharacterRepository;
import repo.CraftingGraphCache;
import repo.DiscChoice;
import repo.EnvConfig;
import repo.InventoryRepository;
import repo.ItemRepository;
import repo.RecipeRepository;
import repo.tp.TpPriceRepository;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * STORY-COV-014: decision branches of {@link CraftingProfitService} over a disposable migrated schema (never public).
 * Expected behavior is taken from the Javadoc of the methods and DOMAIN_SPEC wallet rules: a wallet is read only when the
 * session is authorized and a publication exists (otherwise unknown, never zero); a recipe outside the calculation yields
 * RECIPE_NOT_IN_CALCULATION; the default Forge settings do not use own stock; a failing graph cache is reported, not hidden.
 * Abyssal Scepter (forge id -3105801) needs 20852x1, 19976x100, 12976x250, 19721x250; without a Scroll it buys one for
 * 50 Spirit Shards (currency 23).
 */
class CraftingProfitServiceBranchesPostgresTest {

    private static final String ACC_B = "10000000-0000-0000-0000-00000000000b";
    private static final String ACC_C = "10000000-0000-0000-0000-00000000000c";
    private static final int SCEPTER_RECIPE = -3105801;
    private static final int[][] INPUTS = {{20852, 1}, {19976, 100}, {12976, 250}, {19721, 250}};

    private final String schema = "test_cov014_" + UUID.randomUUID().toString().replace("-", "");
    private Connection con;

    @BeforeEach
    void createIsolatedSchema() throws Exception {
        con = DriverManager.getConnection(EnvConfig.require("DATABASE_URL"), EnvConfig.require("DATABASE_USER"),
                EnvConfig.require("DATABASE_PASSWORD"));
        sql("CREATE SCHEMA " + schema);
        Flyway.configure().dataSource(EnvConfig.require("DATABASE_URL"), EnvConfig.require("DATABASE_USER"),
                        EnvConfig.require("DATABASE_PASSWORD"))
                .schemas(schema).defaultSchema(schema).locations("classpath:db/migration").load().migrate();
        con.setSchema(schema);
        sql("INSERT INTO account_registry (account_id) VALUES ('" + ACC_B + "'), ('" + ACC_C + "')");
        int slot = 0;
        for (int[] in : INPUTS) {
            sql("INSERT INTO account_bank (account_id, slot, item_id, count) VALUES ('" + ACC_B + "', " + slot++ + ", " + in[0] + ", " + in[1] + ")");
        }
    }

    @AfterEach
    void dropIsolatedSchema() throws Exception {
        if (con == null) return;
        try {
            sql("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        } finally {
            con.close();
        }
    }

    private void sql(String s) throws Exception {
        try (Statement st = con.createStatement()) { st.execute(s); }
    }

    private static AccountScope scope(String id) { return AccountScope.of(UUID.fromString(id)); }

    private static long missing(CraftingProfitService.ForgeProjectData d, int itemId) {
        return d.project().items().stream().filter(i -> i.itemId() == itemId).mapToLong(i -> i.missing()).sum();
    }

    private static long owned(CraftingProfitService.ForgeProjectData d, int itemId) {
        return d.project().items().stream().filter(i -> i.itemId() == itemId).mapToLong(i -> i.fromOwned()).sum();
    }

    @Test
    void defaultSettingsPlanDoesNotUseOwnStockEvenWhenTheAccountOwnsAFullSet() throws Exception {
        // ForgeSettings.DEFAULT has useOwn=false: B's Bank is ignored, everything is still to acquire.
        var data = service(scope(ACC_B), new CraftingGraph(List.of()), List.of()).planForgeProject(SCEPTER_RECIPE, 1);

        assertEquals(1, data.project().batches());
        assertEquals(0, owned(data, 19976), "own stock is off by default");
        assertEquals(100, missing(data, 19976));
        assertNull(data.materialProgress(), "no own-stock readiness when own stock is off");
    }

    @Test
    void unknownProjectRecipeHasNoPlanAndNoPathThroughTheProductionWiredConstructor() throws Exception {
        var production = new CraftingProfitService(new CraftingGraphCache(new RecipeRepository()), ProfitInputSessionsForTest.open(con, scope(ACC_C)));

        assertNull(production.forgeProjectItemIds(-999_999_999), "an unknown id has no structural path");
        assertNull(production.planForgeProject(-999_999_999, 1), "an unknown id has no plan");
        assertNull(production.forgeProjectPriceIds(-999_999_999, craft.LegacyForge.SETTINGS));
    }

    @Test
    void walletOfAuthorizedSessionIsReadAndFundsTheVendorStep() throws Exception {
        sql("INSERT INTO account_source_state (account_id, source, generation, completed_at) VALUES ('" + ACC_C + "', 'WALLET', 1, now())");
        sql("INSERT INTO account_wallet (account_id, currency_id, value) VALUES ('" + ACC_C + "', 23, 70)");
        var svc = service(scope(ACC_C), new CraftingGraph(List.of()), List.of());
        svcSession.authorizeWallet(true);

        var data = svc.planForgeProject(SCEPTER_RECIPE, 1, craft.LegacyForge.SETTINGS);

        assertTrue(data.walletKnown(), "an authorized, published wallet is known");
        var shards = data.project().currencies().stream().filter(x -> x.currencyId() == 23).findFirst().orElseThrow();
        assertEquals(50, shards.needed(), "no Scroll owned: bought for 50 Spirit Shards");
        assertEquals(70L, shards.owned(), "the wallet balance of the account is what it owns");
    }

    @Test
    void authorizedSessionWithNeverPublishedWalletIsUnknownNotZero() throws Exception {
        var svc = service(scope(ACC_C), new CraftingGraph(List.of()), List.of());
        svcSession.authorizeWallet(true);

        var data = svc.planForgeProject(SCEPTER_RECIPE, 1, craft.LegacyForge.SETTINGS);

        assertFalse(data.walletKnown());
        var shards = data.project().currencies().stream().filter(x -> x.currencyId() == 23).findFirst().orElseThrow();
        assertNull(shards.owned(), "unknown wallet is null, never zero");
    }

    @Test
    void recipeOutsideTheCalculationHasNoResolutionDetail() throws Exception {
        var svc = service(scope(ACC_B), new CraftingGraph(List.of()), List.of());

        var detail = svc.resolveDetail(424_242, DiscChoice.all(), settings());

        assertEquals(CraftingResolutionDetail.Status.RECIPE_NOT_IN_CALCULATION, detail.status());
        assertEquals(424_242, detail.recipeId());
        assertNull(detail.row());
    }

    @Test
    void visibleRecipeMissingFromTheCraftingGraphHasNoRowAndNoDetail() throws Exception {
        // The visible set names recipe 900, the crafting graph does not contain it: the table has no row for it either.
        Recipe visibleOnly = new Recipe(900, 9000, 1, 0, "Artificer", List.of(new Ingredient(9001, 1)));
        var svc = service(scope(ACC_B), new CraftingGraph(List.of()), List.of(visibleOnly));

        var detail = svc.resolveDetail(900, DiscChoice.all(), settings());

        assertEquals(CraftingResolutionDetail.Status.RECIPE_NOT_IN_CALCULATION, detail.status());
        assertFalse(svc.reload(DiscChoice.all(), settings()).resultsByRecipeId().containsKey(900));
    }

    @Test
    void failingGraphCacheIsReportedAsAFailureNotAsAnEmptyGraph() throws Exception {
        var failing = new CraftingGraphCache(new RecipeRepository()) {
            @Override public CraftingGraph load() { throw new IllegalStateException("boom"); }
            @Override public CraftingGraph loadForSnapshot(Connection c) { throw new IllegalStateException("boom"); }
        };
        var svc = build(scope(ACC_B), failing, List.of());

        var viaForge = assertThrows(RuntimeException.class, () -> svc.forgeProjectItemIds(SCEPTER_RECIPE));
        assertEquals("Failed to load crafting graph cache", viaForge.getMessage());
        var viaReload = assertThrows(RuntimeException.class, () -> svc.reload(DiscChoice.all(), settings()));
        assertEquals("Failed to load crafting graph cache", viaReload.getMessage());
    }

    @Test
    void authorizedWalletIsReadForOrdinaryRecipesThatCostACurrency() throws Exception {
        // Hand-computed: recipe 700 costs 30 of currency 4 (Karma); the account holds 100, so one craft is affordable.
        sql("INSERT INTO account_source_state (account_id, source, generation, completed_at) VALUES ('" + ACC_B + "', 'WALLET', 1, now())");
        sql("INSERT INTO account_wallet (account_id, currency_id, value) VALUES ('" + ACC_B + "', 4, 100)");
        Recipe karma = new Recipe(700, 7000, 1, 0, "Artificer", List.of(), List.of(new CurrencyRequirement(4, 30)));
        var svc = service(scope(ACC_B), new CraftingGraph(List.of(karma)), List.of(karma));
        svcSession.authorizeWallet(true);

        var data = svc.reload(DiscChoice.all(), settings());

        var row = data.resultsByRecipeId().get(700);
        assertNotNull(row, "the currency recipe is part of the calculation");
        assertEquals("KNOWN", row.walletState, "the published wallet was read for the currency recipe");
    }

    private static CraftingSettings settings() {
        return new CraftingSettings(true, false, 0, false, false, false);
    }

    private ProfitInputSession svcSession;

    private CraftingProfitService service(AccountScope scope, CraftingGraph graph, List<Recipe> visible) {
        return build(scope, new CraftingGraphCache(new RecipeRepository()) {
            @Override public CraftingGraph load() { return graph; }
            @Override public CraftingGraph loadForSnapshot(Connection c) { return graph; }
        }, visible);
    }

    private CraftingProfitService build(AccountScope scope, CraftingGraphCache cache, List<Recipe> visible) {
        svcSession = ProfitInputSessionsForTest.open(con, scope);
        return new CraftingProfitService(new RecipeRepository() {
            @Override public List<Recipe> loadRecipes(Connection c, AccountScope s, String discipline) { return visible; }
        }, new InventoryRepository(), new TpPriceRepository() {
            @Override public Map<Integer, PriceQuote> loadTpQuotes(Connection c, Set<Integer> ids) { return Map.of(); }
        }, new ItemRepository() {
            @Override public Map<Integer, ItemInfo> loadItems(Connection c, Set<Integer> ids) { return Map.of(); }
        }, new CharacterRepository(), cache, new CraftingPlanner(), svcSession);
    }

    /** Test-only access to the package-private snapshot-session constructor, as the other service tests do. */
    private static final class ProfitInputSessionsForTest {
        static ProfitInputSession open(Connection con, AccountScope scope) {
            try {
                var c = ProfitInputSession.class.getDeclaredConstructor(Connection.class, AccountScope.class);
                c.setAccessible(true);
                return c.newInstance(con, scope);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }
    }
}
