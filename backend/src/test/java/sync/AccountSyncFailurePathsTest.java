package sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import model.AccountScope;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import repo.Db;
import repo.EnvConfig;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Failure and edge paths of {@code AccountSync}. Specified from the class Javadoc: a credential that does
 * not belong to the requested scope or a malformed/partial payload publishes nothing and the previous
 * published state stays; a well-formed payload replaces the account's rows. Offline fake fetcher,
 * disposable production-migration schema.
 */
class AccountSyncFailurePathsTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String A = "10000000-0000-0000-0000-00000000000a";
    private static final String B = "10000000-0000-0000-0000-00000000000b";

    private final String schema = "test_acct_fail_" + UUID.randomUUID().toString().replace("-", "");
    private Connection admin;

    @BeforeEach
    void setUp() throws Exception {
        admin = DriverManager.getConnection(EnvConfig.require("DATABASE_URL"),
                EnvConfig.require("DATABASE_USER"), EnvConfig.require("DATABASE_PASSWORD"));
        try (Statement st = admin.createStatement()) { st.execute("CREATE SCHEMA " + schema); }
        admin.setSchema(schema);
        Flyway.configure().dataSource(EnvConfig.require("DATABASE_URL"), EnvConfig.require("DATABASE_USER"),
                        EnvConfig.require("DATABASE_PASSWORD"))
                .schemas(schema).defaultSchema(schema).locations("classpath:db/migration").load().migrate();
        System.setProperty(Db.TEST_SCHEMA_PROPERTY, schema);
    }

    @AfterEach
    void tearDown() throws Exception {
        System.clearProperty(Db.TEST_SCHEMA_PROPERTY);
        try (Statement st = admin.createStatement()) { st.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE"); }
        finally { admin.close(); }
    }

    private static JsonNode json(String s) {
        try { return JSON.readTree(s); } catch (Exception e) { throw new AssertionError(e); }
    }

    private static AccountSync.AuthFetcher fetcher(String accountJson, String path, String payload) {
        return url -> {
            if (url.endsWith("/v2/account")) return json(accountJson);
            if (url.endsWith("/v2/account/inventory") && !path.endsWith("/inventory")) return json("[]");
            if (url.endsWith(path)) return json(payload);
            throw new AssertionError("unexpected fetch " + url);
        };
    }

    private static AccountSync.AuthFetcher owner(String path, String payload) {
        return fetcher("{\"id\":\"" + A + "\"}", path, payload);
    }

    private long count(String sql) throws Exception {
        try (Statement st = admin.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private static final AccountScope SCOPE = AccountScope.of(A);

    @Test
    void walletSync_publishesBalancesAndReplacesThePreviousSet() throws Exception {
        AccountSync.syncAccountWallet(SCOPE, owner("/v2/account/wallet", "[{\"id\":1,\"value\":100},{\"id\":2,\"value\":0}]"));
        assertEquals(2, count("SELECT count(*) FROM account_wallet"));
        AccountSync.syncAccountWallet(SCOPE, owner("/v2/account/wallet", "[{\"id\":1,\"value\":150}]"));
        assertEquals(150, count("SELECT value FROM account_wallet WHERE currency_id = 1"));
        assertEquals(0, count("SELECT count(*) FROM account_wallet WHERE currency_id = 2"),
                "a currency the new payload no longer reports is removed");
    }

    @Test
    void luckSync_publishesTheConsumedLuckAndAnEmptyAnswerMeansZero() throws Exception {
        AccountSync.syncAccountLuck(SCOPE, owner("/v2/account/luck", "[{\"id\":\"luck\",\"value\":42}]"));
        assertEquals(42, count("SELECT consumed_luck FROM account_luck"));
        AccountSync.syncAccountLuck(SCOPE, owner("/v2/account/luck", "[]"));
        assertEquals(0, count("SELECT consumed_luck FROM account_luck"));
    }

    @Test
    void recipesSync_replacesUnlocksOfThisAccount() throws Exception {
        AccountSync.syncAccountRecipes(SCOPE, owner("/v2/account/recipes", "[7,8]"));
        AccountSync.syncAccountRecipes(SCOPE, owner("/v2/account/recipes", "[8]"));
        assertEquals(1, count("SELECT count(*) FROM account_recipes"));
        assertEquals(8, count("SELECT recipe_id FROM account_recipes"));
    }

    @Test
    void bankAndMaterialsSync_publishThroughTheMetadataRepairHookWithTheFetchedItemIds() throws Exception {
        List<Integer> bankIds = new ArrayList<>();
        List<Integer> materialIds = new ArrayList<>();
        AccountSync.syncAccountBankImpl(SCOPE, owner("/v2/account/bank", "[null,{\"id\":5,\"count\":3}]"), bankIds::addAll);
        AccountSync.syncAccountMaterialsImpl(SCOPE,
                owner("/v2/account/materials", "[{\"id\":9,\"category\":1,\"count\":4,\"binding\":\"Account\"}]"),
                materialIds::addAll);
        assertEquals(java.util.Arrays.asList(null, 5), bankIds, "an empty slot reaches the repair as null id");
        assertEquals(List.of(9), materialIds);
        assertEquals(2, count("SELECT count(*) FROM account_bank"), "the empty slot is kept as a slot");
        assertEquals(4, count("SELECT count FROM account_materials WHERE item_id = 9"));
        // The public entry points without a repair hook publish the same way.
        AccountSync.syncAccountBank(SCOPE, owner("/v2/account/bank", "[{\"id\":6,\"count\":1}]"));
        AccountSync.syncAccountMaterials(SCOPE, owner("/v2/account/materials", "[{\"id\":10,\"category\":1,\"count\":2}]"));
        assertEquals(6, count("SELECT item_id FROM account_bank"));
        assertEquals(1, count("SELECT count(*) FROM account_materials"));
    }

    @Test
    void sharedInventory_isStoredWithTheBankAndRemovedWhenGone() throws Exception {
        java.util.function.Function<String, AccountSync.AuthFetcher> fetch = inventory -> url -> {
            if (url.endsWith("/v2/account")) return json("{\"id\":\"" + A + "\"}");
            if (url.endsWith("/v2/account/bank")) return json("[{\"id\":6,\"count\":1}]");
            if (url.endsWith("/v2/account/inventory")) return json(inventory);
            throw new AssertionError("unexpected fetch " + url);
        };
        List<Integer> ids = new ArrayList<>();
        AccountSync.syncAccountBankImpl(SCOPE, fetch.apply("[null,{\"id\":8,\"count\":4,\"binding\":\"Account\"}]"), ids::addAll);
        assertTrue(ids.contains(8));
        assertEquals(2, count("SELECT count(*) FROM account_shared_inventory"), "null slot kept as a slot");
        assertEquals(4, count("SELECT count FROM account_shared_inventory WHERE item_id = 8"));
        AccountSync.syncAccountBankImpl(SCOPE, fetch.apply("[]"), x -> {});
        assertEquals(0, count("SELECT count(*) FROM account_shared_inventory"));
        assertEquals(1, count("SELECT count(*) FROM account_bank"));
    }

    @Test
    void credentialOfAnotherAccount_isRefusedAndNothingIsWritten() throws Exception {
        AccountSync.syncAccountRecipes(SCOPE, owner("/v2/account/recipes", "[7]"));
        var other = fetcher("{\"id\":\"" + B + "\"}", "/v2/account/recipes", "[99]");
        var ex = assertThrows(IllegalStateException.class, () -> AccountSync.syncAccountRecipes(SCOPE, other));
        assertTrue(ex.getMessage().contains("different"));
        assertEquals(7, count("SELECT recipe_id FROM account_recipes"), "the previous state stays");
        assertEquals(1, count("SELECT count(*) FROM account_recipes"));
    }

    @Test
    void credentialOwnerMatchIgnoresCase() throws Exception {
        AccountSync.syncAccountLuck(SCOPE, fetcher("{\"id\":\"" + A.toUpperCase() + "\"}", "/v2/account/luck", "[]"));
        assertEquals(1, count("SELECT count(*) FROM account_luck"));
    }

    @Test
    void malformedPayloadOnASecondRun_keepsTheFirstRunsPublishedRows() throws Exception {
        AccountSync.syncAccountWallet(SCOPE, owner("/v2/account/wallet", "[{\"id\":1,\"value\":5}]"));
        assertThrows(RuntimeException.class, () ->
                AccountSync.syncAccountWallet(SCOPE, owner("/v2/account/wallet", "[{\"id\":1,\"value\":7},{\"id\":2,\"value\":-1}]")));
        assertEquals(5, count("SELECT value FROM account_wallet WHERE currency_id = 1"));
        assertEquals(1, count("SELECT count(*) FROM account_wallet"));
    }

    @Test
    void unavailableUpstream_publishesNothing() {
        AccountSync.AuthFetcher failing = url -> { throw new java.io.IOException("HTTP 503"); };
        assertThrows(java.io.IOException.class, () -> AccountSync.syncAccountBank(SCOPE, failing));
    }

    @Test
    void parseAccountId_rejectsMissingBlankAndNonTextualIds() {
        for (String bad : new String[]{"null", "[]", "{}", "{\"id\":\"  \"}", "{\"id\":5}"}) {
            assertThrows(IllegalArgumentException.class, () -> AccountSync.parseAccountId(json(bad)), bad);
        }
        assertThrows(IllegalArgumentException.class, () -> AccountSync.parseAccountId(null));
        assertEquals("abc", AccountSync.parseAccountId(json("{\"id\":\"abc\"}")));
    }

    @Test
    void parseWallet_rejectsEveryMalformedShapeAndDuplicateCurrencies() {
        assertThrows(RuntimeException.class, () -> AccountSync.parseWallet(null));
        assertThrows(RuntimeException.class, () -> AccountSync.parseWallet(json("{}")));
        for (String bad : new String[]{"[5]", "[{\"id\":\"1\",\"value\":1}]", "[{\"id\":0,\"value\":1}]",
                "[{\"id\":1,\"value\":1.5}]", "[{\"id\":1,\"value\":\"x\"}]", "[{\"id\":1,\"value\":-2}]",
                "[{\"id\":1,\"value\":99999999999999999999}]", "[{\"id\":1}]",
                "[{\"id\":1,\"value\":1},{\"id\":1,\"value\":2}]"}) {
            assertThrows(RuntimeException.class, () -> AccountSync.parseWallet(json(bad)), bad);
        }
        assertEquals(java.util.Map.of(3, 10_000_000_000L), AccountSync.parseWallet(json("[{\"id\":3,\"value\":10000000000}]")));
        assertTrue(AccountSync.parseWallet(json("[]")).isEmpty());
    }

    @Test
    void parseBankSlots_rejectsMalformedSlotsButAcceptsEmptySlots() {
        assertThrows(RuntimeException.class, () -> AccountSync.parseBankSlots(null));
        assertThrows(RuntimeException.class, () -> AccountSync.parseBankSlots(json("{}")));
        for (String bad : new String[]{"[5]", "[{\"id\":0,\"count\":1}]", "[{\"id\":\"x\",\"count\":1}]",
                "[{\"id\":1,\"count\":0}]", "[{\"id\":1}]", "[{\"id\":1,\"count\":1.5}]"}) {
            assertThrows(RuntimeException.class, () -> AccountSync.parseBankSlots(json(bad)), bad);
        }
        var slots = AccountSync.parseBankSlots(json("[null,{\"id\":4,\"count\":2}]"));
        assertEquals(2, slots.size());
        assertEquals(null, slots.get(0).itemId());
        assertEquals(1, slots.get(1).slot());
    }

    @Test
    void parseMaterialStacks_rejectsMalformedEntries() {
        assertThrows(RuntimeException.class, () -> AccountSync.parseMaterialStacks(null));
        assertThrows(RuntimeException.class, () -> AccountSync.parseMaterialStacks(json("{}")));
        for (String bad : new String[]{"[5]", "[null]", "[{\"id\":0,\"category\":1,\"count\":1}]",
                "[{\"id\":1,\"category\":-1,\"count\":1}]", "[{\"id\":1,\"category\":1,\"count\":-1}]",
                "[{\"id\":1,\"category\":1}]", "[{\"id\":1,\"category\":1,\"count\":1,\"binding\":5}]"}) {
            assertThrows(RuntimeException.class, () -> AccountSync.parseMaterialStacks(json(bad)), bad);
        }
        var ok = AccountSync.parseMaterialStacks(json("[{\"id\":1,\"category\":0,\"count\":0}]"));
        assertEquals(1, ok.size());
        assertEquals(0, ok.get(0).count());
    }

    @Test
    void parseAccountRecipeIds_rejectsNonPositiveAndNonIntegerIds() {
        assertThrows(RuntimeException.class, () -> AccountSync.parseAccountRecipeIds(null));
        assertThrows(RuntimeException.class, () -> AccountSync.parseAccountRecipeIds(json("{}")));
        for (String bad : new String[]{"[0]", "[-3]", "[\"7\"]", "[1.5]", "[null]"}) {
            assertThrows(RuntimeException.class, () -> AccountSync.parseAccountRecipeIds(json(bad)), bad);
        }
        assertEquals(List.of(7, 8), AccountSync.parseAccountRecipeIds(json("[7,8]")));
        assertTrue(AccountSync.parseAccountRecipeIds(json("[]")).isEmpty());
    }

    @Test
    void parseConsumedLuck_acceptsZeroOrOneLuckEntryOnly() {
        assertEquals(0, AccountSync.parseConsumedLuck(json("[]")));
        assertEquals(7, AccountSync.parseConsumedLuck(json("[{\"id\":\"luck\",\"value\":7}]")));
        assertThrows(IllegalArgumentException.class, () -> AccountSync.parseConsumedLuck(null));
        for (String bad : new String[]{"{}", "[{\"id\":\"luck\",\"value\":1},{\"id\":\"luck\",\"value\":2}]", "[5]",
                "[{\"id\":\"gold\",\"value\":1}]", "[{\"id\":\"luck\",\"value\":\"1\"}]",
                "[{\"id\":\"luck\",\"value\":-1}]", "[{\"id\":\"luck\",\"value\":1.5}]",
                "[{\"id\":\"luck\",\"value\":99999999999999999999}]"}) {
            assertThrows(IllegalArgumentException.class, () -> AccountSync.parseConsumedLuck(json(bad)), bad);
        }
    }
}
