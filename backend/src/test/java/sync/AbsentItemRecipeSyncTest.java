package sync;

import api.TaskDeadline;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import repo.Db;
import repo.EnvConfig;

import java.io.IOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * STORY-SYNC-011: items the detail batch omits are requested individually; a confirmed 404 absence skips
 * the recipes that refer to the item, in the owner full refresh and the incremental (safe) sync. Isolated
 * schema, in-memory upstreams, no live GW2 call.
 */
class AbsentItemRecipeSyncTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    /** Live data: recipe 6526 outputs the absent item 36578 and has three ingredients. */
    private static final int ABSENT_OUTPUT = 36578;
    private static final int ABSENT_INGREDIENT = 99835;

    private final String schema = "test_absent_item_" + UUID.randomUUID().toString().replace("-", "");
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
        ItemSync.fetcher = api.Gw2ApiClient::getPublicArray;
        RecipeSync.fetcher = api.Gw2ApiClient::getPublicArray;
        ItemSync.singleFetcher = url -> { throw new IOException("single item fetch not stubbed"); };
        System.clearProperty(Db.TEST_SCHEMA_PROPERTY);
        try (Statement st = admin.createStatement()) { st.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE"); }
        finally { admin.close(); }
    }

    private void exec(String sql) throws Exception { try (Statement st = admin.createStatement()) { st.execute(sql); } }

    private String scalar(String sql) throws Exception {
        try (Statement st = admin.createStatement(); ResultSet rs = st.executeQuery(sql)) { return rs.next() ? rs.getString(1) : null; }
    }

    private static JsonNode json(String s) {
        try { return JSON.readTree(s); } catch (Exception e) { throw new AssertionError(e); }
    }

    private static List<Integer> requested(String url) {
        return java.util.Arrays.stream(url.substring(url.indexOf("ids=") + 4).replaceAll("&.*$", "").split(","))
                .map(Integer::valueOf).toList();
    }

    private static String itemJson(int id) {
        return "{\"id\":" + id + ",\"name\":\"I" + id + "\",\"type\":\"Trophy\",\"rarity\":\"Basic\",\"vendor_value\":1}";
    }

    private static String recipeJson(int id, int out, int... ingredients) {
        String ing = java.util.Arrays.stream(ingredients)
                .mapToObj(i -> "{\"type\":\"Item\",\"id\":" + i + ",\"count\":2}").collect(Collectors.joining(","));
        return "{\"id\":" + id + ",\"type\":\"Refinement\",\"output_item_id\":" + out + ",\"output_item_count\":1,\"min_rating\":0,"
                + "\"time_to_craft_ms\":1,\"disciplines\":[\"Cook\"],\"chat_link\":\"[&A]\",\"ingredients\":[" + ing + "]}";
    }

    private static boolean isRecipeCatalog(String url) {
        return url.contains("/v2/recipes") && !url.contains("ids=");
    }

    /** Recipes: 6526 (absent output, three ingredients), 6527 (absent ingredient), 6528 (healthy). */
    private void recipeUpstream() {
        List<String> all = List.of(recipeJson(6526, ABSENT_OUTPUT, 10, 11, 12),
                recipeJson(6527, 20, ABSENT_INGREDIENT, 13),
                recipeJson(6528, 21, 10, 14));
        RecipeSync.fetcher = url -> isRecipeCatalog(url) ? json("[6526,6527,6528]")
                : json(all.stream().collect(Collectors.joining(",", "[", "]")));
    }

    /** The batch answers 206 without the given ids (omitted), the others are returned. */
    private void itemBatchOmitting(Set<Integer> omitted) {
        ItemSync.fetcher = url -> json(requested(url).stream().filter(i -> !omitted.contains(i))
                .map(AbsentItemRecipeSyncTest::itemJson).collect(Collectors.joining(",", "[", "]")));
    }

    private void singles(Set<Integer> absent, List<String> asked) {
        ItemSync.singleFetcher = url -> {
            asked.add(url);
            int id = Integer.parseInt(url.substring(url.lastIndexOf('/') + 1));
            return absent.contains(id) ? null : json(itemJson(id));
        };
    }

    private void staleCachedRow() throws Exception {
        exec("INSERT INTO items (item_id, name) VALUES (10, 'x')");
        exec("INSERT INTO recipes (recipe_id, type, output_item_id) VALUES (6526, 'Refinement', " + ABSENT_OUTPUT + ")");
        exec("INSERT INTO recipe_ingredients (recipe_id, item_id, count) VALUES (6526, 10, 1)");
    }

    @Test
    void full_omittedIdThatTheIndividualRequestReturnsIsStoredAndNothingIsSkipped() throws Exception {
        recipeUpstream();
        itemBatchOmitting(Set.of(ABSENT_OUTPUT));
        List<String> asked = new ArrayList<>();
        singles(Set.of(), asked);

        RecipeSync.syncAllRecipesFull(TaskDeadline.start());

        assertEquals(List.of("https://api.guildwars2.com/v2/items/" + ABSENT_OUTPUT), asked);
        assertEquals("I" + ABSENT_OUTPUT, scalar("SELECT name FROM items WHERE item_id=" + ABSENT_OUTPUT));
        assertEquals("3", scalar("SELECT count(*) FROM recipes"));
        assertEquals("t", scalar("SELECT complete FROM recipe_catalog_publication"));
        assertEquals("", scalar("SELECT array_to_string(skipped_recipe_ids, ',') FROM recipe_catalog_publication"));
    }

    @Test
    void full_confirmedAbsentItemsSkipTheirRecipes_recordIds_removeStaleRow_publishOthers() throws Exception {
        staleCachedRow();
        recipeUpstream();
        itemBatchOmitting(Set.of(ABSENT_OUTPUT, ABSENT_INGREDIENT));
        singles(Set.of(ABSENT_OUTPUT, ABSENT_INGREDIENT), new ArrayList<>());

        RecipeSync.syncAllRecipesFull(TaskDeadline.start());

        assertEquals("6528", scalar("SELECT string_agg(recipe_id::text, ',') FROM recipes"), "only the healthy recipe stays");
        assertNull(scalar("SELECT 1 FROM recipe_ingredients WHERE recipe_id IN (6526, 6527)"));
        assertEquals("2", scalar("SELECT count(*) FROM recipe_ingredients WHERE recipe_id=6528"));
        assertEquals("t", scalar("SELECT complete FROM recipe_catalog_publication"));
        assertEquals("6526,6527", scalar("SELECT array_to_string(skipped_recipe_ids, ',') FROM recipe_catalog_publication"));
        assertNull(scalar("SELECT 1 FROM items WHERE item_id IN (" + ABSENT_OUTPUT + "," + ABSENT_INGREDIENT + ")"));
        assertEquals("I21", scalar("SELECT name FROM items WHERE item_id=21"));

        // Unchanged catalog: the incremental sync skips it, an owner full refresh stays idempotent.
        assertFalse(RecipeSync.syncAllRecipesGlobalSafe(), "unchanged catalog with absent-item recipes is skipped");
        RecipeSync.syncAllRecipesFull(TaskDeadline.start());
        assertEquals("6528", scalar("SELECT string_agg(recipe_id::text, ',') FROM recipes"));
        // A changed catalog still syncs.
        RecipeSync.fetcher = url -> isRecipeCatalog(url) ? json("[6526,6527,6528,6529]")
                : json("[" + recipeJson(6529, 22, 10) + "]");
        assertTrue(RecipeSync.syncAllRecipesGlobalSafe());
    }

    @Test
    void full_individualRequestServerErrorFailsTheRunWithNothingHalfPublished() throws Exception {
        recipeUpstream();
        itemBatchOmitting(Set.of(ABSENT_OUTPUT));
        ItemSync.singleFetcher = url -> { throw new RuntimeException("GET " + url + " failed: HTTP 500"); };

        assertThrows(RuntimeException.class, () -> RecipeSync.syncAllRecipesFull(TaskDeadline.start()));

        assertEquals("f", scalar("SELECT complete FROM recipe_catalog_publication"));
        assertEquals("0", scalar("SELECT count(*) FROM items"), "the batch with the unresolved id is not committed");
        assertEquals("0", scalar("SELECT count(*) FROM recipe_ingredients"));
    }

    @Test
    void full_unexpectedOrDuplicateItemIdStillFails_andFullItemRefreshStaysStrict() throws Exception {
        recipeUpstream();
        singles(Set.of(), new ArrayList<>());
        ItemSync.fetcher = url -> json("[" + itemJson(10) + "," + itemJson(99999) + "]");
        assertThrows(IllegalStateException.class, () -> RecipeSync.syncAllRecipesFull(TaskDeadline.start()));
        ItemSync.fetcher = url -> json("[" + itemJson(10) + "," + itemJson(10) + "]");
        assertThrows(IllegalStateException.class, () -> RecipeSync.syncAllRecipesFull(TaskDeadline.start()));
        // Owner "Refresh all items" is unchanged: an omitted id fails and no individual request is made.
        List<String> asked = new ArrayList<>();
        singles(Set.of(), asked);
        ItemSync.fetcher = url -> url.endsWith("/v2/items") ? json("[1,2]") : json("[" + itemJson(1) + "]");
        assertThrows(IllegalStateException.class, () -> ItemSync.syncAllItemsFull(TaskDeadline.start()));
        assertTrue(asked.isEmpty());
    }

    @Test
    void safe_confirmedAbsentItemsSkipTheirRecipesWithoutFailing() throws Exception {
        staleCachedRow();
        recipeUpstream();
        itemBatchOmitting(Set.of(ABSENT_OUTPUT, ABSENT_INGREDIENT));
        singles(Set.of(ABSENT_OUTPUT, ABSENT_INGREDIENT), new ArrayList<>());

        assertTrue(RecipeSync.syncAllRecipesGlobalSafe());

        assertEquals("6528", scalar("SELECT string_agg(recipe_id::text, ',') FROM recipes"));
        assertNull(scalar("SELECT 1 FROM recipe_ingredients WHERE recipe_id IN (6526, 6527)"));
        assertEquals("t", scalar("SELECT complete FROM recipe_catalog_publication"));
        assertEquals("6526,6527", scalar("SELECT array_to_string(skipped_recipe_ids, ',') FROM recipe_catalog_publication"));
        assertFalse(RecipeSync.syncAllRecipesGlobalSafe(), "unchanged catalog is skipped on the next run");
    }

    @Test
    void safe_omittedItemWithStaleCachedRowIsStillConfirmedAndItsRecipeSkipped() throws Exception {
        recipeUpstream();
        exec("INSERT INTO items (item_id, name) VALUES (" + ABSENT_OUTPUT + ", 'stale')");
        itemBatchOmitting(Set.of(ABSENT_OUTPUT));
        List<String> asked = new ArrayList<>();
        singles(Set.of(ABSENT_OUTPUT), asked);

        assertTrue(RecipeSync.syncAllRecipesGlobalSafe());

        assertEquals(List.of("https://api.guildwars2.com/v2/items/" + ABSENT_OUTPUT), asked);
        assertNull(scalar("SELECT 1 FROM recipes WHERE recipe_id = 6526"));
        assertEquals("6526", scalar("SELECT array_to_string(skipped_recipe_ids, ',') FROM recipe_catalog_publication"));
    }

    @Test
    void singleItemRequest_onlyStatus200ConfirmsAndOnly404ConfirmsAbsence() throws Exception {
        String url = "https://api.guildwars2.com/v2/items/1";
        assertEquals(1, ItemSync.singleItemFromStatus(200, url, itemJson(1)).get("id").asInt());
        assertNull(ItemSync.singleItemFromStatus(404, url, "{}"));
        for (int status : new int[] {206, 204, 201, 500, 429}) {
            assertThrows(IllegalStateException.class, () -> ItemSync.singleItemFromStatus(status, url, itemJson(1)));
        }
    }
}
