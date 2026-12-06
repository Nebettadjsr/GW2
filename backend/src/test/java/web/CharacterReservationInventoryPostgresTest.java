package web;

import application.CachedCraftingProfitService;
import application.CraftingProfitService;
import application.ProfitInputSession;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import craft.CharacterAllocation;
import craft.CraftingGraph;
import craft.CraftingPlanner;
import craft.CraftingSettings;
import craft.Ingredient;
import craft.PriceQuote;
import craft.Recipe;
import model.AccountScope;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import repo.CharacterRepository;
import repo.CraftingGraphCache;
import repo.Db;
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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * STORY-MAT-008: character inventory stack reservations against the real inventory SQL in a disposable schema.
 * Aria: bag 0 (capacity 20) slot 0 = 100 tradeable; bag 1 slot 0 = 50 account-bound (in-game position 20); one
 * equipped copy (5, never owned). Bran: bag 0 slot 3 = 70. Bank 30, Materials 40.
 */
class CharacterReservationInventoryPostgresTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final AccountScope A = AccountScope.of(AuthorizedRequests.ACCOUNT_ID);
    private final String schema = "test_charres_" + UUID.randomUUID().toString().replace("-", "");
    private final InventoryRepository inventory = new InventoryRepository();
    private Connection admin;
    private MockMvc mvc;

    @BeforeEach
    void createIsolatedSchema() throws Exception {
        admin = DriverManager.getConnection(EnvConfig.require("DATABASE_URL"), EnvConfig.require("DATABASE_USER"),
                EnvConfig.require("DATABASE_PASSWORD"));
        execute("CREATE SCHEMA " + schema);
        Flyway.configure().dataSource(EnvConfig.require("DATABASE_URL"), EnvConfig.require("DATABASE_USER"),
                        EnvConfig.require("DATABASE_PASSWORD"))
                .schemas(schema).defaultSchema(schema).locations("classpath:db/migration").load().migrate();
        admin.setSchema(schema);
        String a = "'" + A.accountId() + "'";
        execute("INSERT INTO account_registry (account_id) VALUES (" + a + ")",
                "INSERT INTO account_bank (account_id, slot, item_id, count) VALUES (" + a + ", 0, 200, 30)",
                "INSERT INTO account_materials (account_id, item_id, count) VALUES (" + a + ", 200, 40)",
                "INSERT INTO character_bag_layout_publication (account_id) VALUES (" + a + ")",
                "INSERT INTO characters (account_id, character_id, name) VALUES (" + a + ", 1, 'Aria'), (" + a + ", 2, 'Bran')",
                "INSERT INTO character_bags (account_id, character_id, bag_index, installed, container_item_id, capacity)"
                        + " VALUES (" + a + ", 1, 0, true, 9, 20), (" + a + ", 1, 1, true, 9, 20),"
                        + " (" + a + ", 2, 0, true, 9, 20)",
                "INSERT INTO character_items (account_id, character_id, location, bag_index, slot_index, item_id, count, binding)"
                        + " VALUES (" + a + ", 1, 'BAG', 0, 0, 200, 100, NULL),"
                        + " (" + a + ", 1, 'BAG', 1, 0, 200, 50, 'Account'),"
                        + " (" + a + ", 2, 'BAG', 0, 3, 200, 70, NULL)",
                "INSERT INTO character_items (account_id, character_id, location, equipment_slot, item_id, count)"
                        + " VALUES (" + a + ", 1, 'EQUIPMENT', 'Helm', 200, 5)");
        System.setProperty(Db.TEST_SCHEMA_PROPERTY, schema);
        mvc = MockMvcBuilders.standaloneSetup(new CraftingProfitApiController(new LocalCalculation(),
                        new web.access.AccountAccessHttp("")))
                .defaultRequest(AuthorizedRequests.defaultRequest())
                .setControllerAdvice(new ApiExceptionHandler()).build();
    }

    @AfterEach
    void dropIsolatedSchema() throws Exception {
        System.clearProperty(Db.TEST_SCHEMA_PROPERTY);
        if (admin == null) return;
        try { execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE"); }
        finally { admin.close(); }
    }

    private InventoryRepository.CoordinatedInventory load(Map<String, Map<Integer, Integer>> targets,
                                                          List<CharacterAllocation> hints) throws Exception {
        return inventory.loadOwnedInventoryForCharacters(admin, A, Set.of("Aria", "Bran"), Set.of(), Set.of(),
                Map.of(), Map.of(), List.of(), false, targets, hints);
    }

    private static int sellable(InventoryRepository.CoordinatedInventory inv) {
        return inv.sellable().getOrDefault(200, 0);
    }

    private static int accountBound(InventoryRepository.CoordinatedInventory inv) {
        return inv.accountBound().getOrDefault(200, 0);
    }

    @Test
    void noCharacterReservationLeavesEveryCountUntouched() throws Exception {
        var inv = load(Map.of(), List.of());
        assertEquals(240, sellable(inv));
        assertEquals(50, accountBound(inv));
    }

    @Test
    void snapshotWithoutBagManifestKeepsBagsApartAndSubtractsTheTargetOnce() throws Exception {
        execute("DELETE FROM character_bag_layout_publication", "DELETE FROM character_bags");
        var inv = load(Map.of("Aria", Map.of(200, 50)), List.of());
        // Both stacks sit at slot 0 of different bags: the 50 come from bag 0 only, not from each.
        assertEquals(240 - 50, sellable(inv));
        assertEquals(50, accountBound(inv));
    }

    @Test
    void targetWithoutMatchingHintsIsTakenInAscendingInGameOrderFromThatCharacterOnly() throws Exception {
        var inv = load(Map.of("Aria", Map.of(200, 120)), List.of());
        // 100 from bag 0 slot 0 (position 0), then 20 from the account-bound stack at position 20.
        assertEquals(240 - 100, sellable(inv), "Bran, Bank, Materials keep their counts; the equipped copy is not owned");
        assertEquals(30, accountBound(inv));
    }

    @Test
    void completeMatchingHintsAreUsedAsGivenInsteadOfSlotOrder() throws Exception {
        var hints = List.of(
                new CharacterAllocation("Aria", 0, 200, 0, 100, null, null),
                new CharacterAllocation("Aria", 20, 200, 50, 50, "Account", null));
        var inv = load(Map.of("Aria", Map.of(200, 50)), hints);
        assertEquals(240, sellable(inv));
        assertEquals(0, accountBound(inv));
    }

    @Test
    void changedLayoutFallsBackToSlotOrderForTheWholeTarget() throws Exception {
        var staleHints = List.of(
                new CharacterAllocation("Aria", 0, 200, 0, 90, null, null),   // the stack held 90 when observed
                new CharacterAllocation("Aria", 20, 200, 50, 50, "Account", null));
        var inv = load(Map.of("Aria", Map.of(200, 50)), staleHints);
        assertEquals(240 - 50, sellable(inv));
        assertEquals(50, accountBound(inv));
    }

    @Test
    void targetAboveStockReservesAllBagStacksButNotEquipmentOtherCharactersBankOrMaterials() throws Exception {
        var inv = load(Map.of("Aria", Map.of(200, 5000)), List.of());
        assertEquals(70 + 30 + 40, sellable(inv));
        assertEquals(0, accountBound(inv));
    }

    @Test
    void twoCharactersReserveTheSameItemIndependently() throws Exception {
        var inv = load(Map.of("Aria", Map.of(200, 30), "Bran", Map.of(200, 20)), List.of());
        assertEquals(240 - 50, sellable(inv));
        assertEquals(50, accountBound(inv));
    }

    @Test
    void hintsOfOneCharacterNeverApplyToAnother() throws Exception {
        var hintsForBran = List.of(new CharacterAllocation("Bran", 0, 200, 50, 50, "Account", null));
        var inv = load(Map.of("Aria", Map.of(200, 50)), hintsForBran);
        assertEquals(240 - 50, sellable(inv), "Aria has no hints of her own, so slot order applies");
    }

    @Test
    void aRecipeUsingTheReservedCharacterStackNoLongerCountsItAsOwned() throws Exception {
        // The planner caps one calculation's demand, so keep the total owned stock below that cap.
        execute("DELETE FROM account_materials", "DELETE FROM account_bank");
        String base = "\"useOwnMats\":true,\"allowBuying\":false,\"materialProtectionEnabled\":true,\"protectedItemIds\":[]";
        String none = "{" + base + "}";
        String reserved = "{" + base + ",\"protectedCharacterQuantities\":{\"Aria\":{\"200\":120}}}";
        String other = "{" + base + ",\"protectedCharacterQuantities\":{\"Aria\":{\"200\":20}}}";
        String disabled = "{\"useOwnMats\":true,\"allowBuying\":false,\"materialProtectionEnabled\":false,"
                + "\"protectedCharacterQuantities\":{\"Aria\":{\"200\":120}}}";

        JsonNode baseline = calculate(false, none);
        JsonNode table = calculate(false, reserved);
        JsonNode detail = calculate(true, reserved);
        JsonNode changed = calculate(false, other);

        int owned = craftable(baseline);
        assertEquals(220, owned, "100 + 50 + 70; the equipped copy is not owned");
        assertEquals(owned - 120, craftable(table), "120 reserved units of Aria's bag are not owned stock");
        assertEquals(table.get("rows").get(0), detail.get("row"), "detail uses the same effective reservations");
        assertEquals(owned - 120, detail.get("tree").get("children").get(0).get("inventoryQuantity").asInt());
        assertEquals(JSON.readTree("{\"Aria\":{\"200\":120}}"), table.get("settings").get("protectedCharacterQuantities"));
        assertEquals(owned - 20, craftable(changed));
        assertNotEquals(table.get("settings"), changed.get("settings"), "requests differing only in character reservations differ");
        assertEquals(craftable(baseline), craftable(calculate(false, disabled)), "disabled protection changes nothing");
        assertEquals(70 + 150, new InventoryRepository().loadOwnedInventory(admin, A).get(200),
                "cached inventory is never edited");
    }

    @Test
    void settingsCarryingDifferentCharacterReservationsAreNotEqualInTheirEffectiveForm() throws Exception {
        CraftingSettings a = CraftingSettingsJsonFixture.fromSettingsJson(
                "{\"materialProtectionEnabled\":true,\"protectedCharacterQuantities\":{\"Aria\":{\"200\":5}}}");
        CraftingSettings b = CraftingSettingsJsonFixture.fromSettingsJson(
                "{\"materialProtectionEnabled\":true,\"protectedCharacterQuantities\":{\"Bran\":{\"200\":5}}}");
        assertNotEquals(a.protectedCharacterQuantities, b.protectedCharacterQuantities);
        assertEquals(Map.of("Aria", Map.of(200, 5)), a.protectedCharacterQuantities);
    }

    private static int craftable(JsonNode result) {
        return result.get("rows").get(0).get("craftableCount").asInt();
    }

    private JsonNode calculate(boolean detail, String settings) throws Exception {
        String calculation = "{\"scope\":{\"kind\":\"ALL\"},\"settings\":" + settings + "}";
        String request = detail ? "{\"recipeId\":7,\"calculation\":" + calculation + "}" : calculation;
        String body = mvc.perform(post(detail ? "/api/crafting/profit/resolution" : "/api/crafting/profit")
                        .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JSON.readTree(body);
    }

    private void execute(String... sql) throws Exception {
        try (Statement statement = admin.createStatement()) {
            for (String query : sql) statement.execute(query);
        }
    }

    private final class LocalCalculation extends CachedCraftingProfitService {
        private LocalCalculation() { super(null, null, null, null, null, null, null, null); }

        @Override
        public ProfitOutcome profit(AccountScope scope, DiscChoice choice, CraftingSettings settings,
                KeyedAdmission keyed, application.access.AccountContext readContext) throws Exception {
            try (ProfitInputSession session = ProfitInputSession.open(scope)) {
                return new ProfitOutcome(service(session).reload(choice, settings), null);
            }
        }

        @Override
        public ResolutionOutcome resolution(AccountScope scope, int recipeId, DiscChoice choice,
                                            CraftingSettings settings, String basedOnCalculationId,
                                            String basedOnOrderBookVersion, KeyedAdmission keyed,
                                            application.access.AccountContext readContext) throws Exception {
            return resolution(scope, recipeId, choice, settings, basedOnCalculationId, keyed, readContext);
        }

        @Override
        public ResolutionOutcome resolution(AccountScope scope, int recipeId, DiscChoice choice,
                                             CraftingSettings settings, String basedOnCalculationId,
                KeyedAdmission keyed, application.access.AccountContext readContext) throws Exception {
            try (ProfitInputSession session = ProfitInputSession.open(scope)) {
                return new ResolutionOutcome(service(session).resolveDetail(recipeId, choice, settings),
                        CONSISTENCY_FRESH_CALCULATION, null);
            }
        }
    }

    private CraftingProfitService service(ProfitInputSession session) {
        List<Recipe> recipes = List.of(new Recipe(7, 100, 1, 0, "Artificer", List.of(new Ingredient(200, 1))));
        RecipeRepository recipeRepository = new RecipeRepository() {
            @Override public List<Recipe> loadRecipes(Connection con, AccountScope scope, String discipline) {
                return recipes;
            }
            @Override public List<Recipe> loadRecipesForCharacter(Connection con, AccountScope scope,
                                                                  String character, String discipline) {
                return recipes;
            }
        };
        ItemRepository items = new ItemRepository() {
            @Override public Map<Integer, ItemInfo> loadItems(Connection con, Set<Integer> ids) { return Map.of(); }
        };
        TpPriceRepository prices = new TpPriceRepository() {
            @Override public Map<Integer, PriceQuote> loadTpQuotes(Connection con, Set<Integer> ids) {
                return Map.of(100, new PriceQuote(1000, 1000), 200, new PriceQuote(2, 3));
            }
        };
        CharacterRepository characters = new CharacterRepository() {
            @Override public List<DiscRow> loadAllCharacterCrafting(Connection con, AccountScope scope) {
                return List.of(new DiscRow("Aria", "Artificer", 400, true), new DiscRow("Bran", "Artificer", 400, true));
            }
        };
        CraftingGraphCache graph = new CraftingGraphCache(recipeRepository) {
            @Override public CraftingGraph loadForSnapshot(Connection con) { return new CraftingGraph(recipes); }
        };
        return new CraftingProfitService(recipeRepository, inventory, prices, items,
                characters, graph, new CraftingPlanner(), session);
    }
}
