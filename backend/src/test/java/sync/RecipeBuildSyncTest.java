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

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * KP-32: the periodic safe recipe sync reloads all recipe details when the game build ({@code /v2/build})
 * differs from the build stored with the last complete publication. Isolated production-migration schema,
 * in-memory upstream, no live call.
 */
class RecipeBuildSyncTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    private final String schema = "test_recipe_build_" + UUID.randomUUID().toString().replace("-", "");
    private Connection admin;
    private final List<String> urls = new ArrayList<>();
    private final AtomicReference<Object> build = new AtomicReference<>(100);
    private volatile int ingredient = 500;
    private volatile int failDetailFrom = Integer.MAX_VALUE;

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
        RecipeSync.fetcher = this::upstream;
        ItemSync.fetcher = url -> { urls.add(url); return json(requested(url).stream()
                .map(i -> "{\"id\":" + i + ",\"name\":\"I\",\"type\":\"Trophy\",\"rarity\":\"Basic\",\"vendor_value\":1}")
                .collect(Collectors.joining(",", "[", "]"))); };
    }

    @AfterEach
    void tearDown() throws Exception {
        ItemSync.fetcher = api.Gw2ApiClient::getPublicArray;
        RecipeSync.fetcher = RecipeSync::fetchPublic;
        System.clearProperty(Db.TEST_SCHEMA_PROPERTY);
        try (Statement st = admin.createStatement()) { st.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE"); }
        finally { admin.close(); }
    }

    private JsonNode upstream(String url) throws Exception {
        urls.add(url);
        if (url.equals(RecipeSync.BUILD_URL)) {
            Object b = build.get();
            if (b instanceof Exception e) throw e;
            return json(b instanceof String s ? s : "{\"id\":" + b + "}");
        }
        if (!url.contains("ids=")) return json("[1,2,3]");
        List<Integer> ids = requested(url);
        if (ids.get(0) >= failDetailFrom) throw new java.io.IOException("boom");
        return json(ids.stream().map(i -> "{\"id\":" + i + ",\"type\":\"Refinement\",\"output_item_id\":" + (1000 + i)
                + ",\"output_item_count\":1,\"min_rating\":0,\"time_to_craft_ms\":1,\"disciplines\":[\"Cook\"],"
                + "\"chat_link\":\"[&A]\",\"ingredients\":[{\"item_id\":" + ingredient + ",\"count\":2}]}")
                .collect(Collectors.joining(",", "[", "]")));
    }

    private long detailRequests() { return urls.stream().filter(u -> u.contains("/v2/recipes?ids=")).count(); }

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

    @Test
    void noStoredBuild_reloadsOnce_thenSameBuildAndIdsDoNoDetailRequests() throws Exception {
        assertTrue(RecipeSync.syncAllRecipesGlobalSafe());
        assertEquals("100", scalar("SELECT game_build FROM recipe_catalog_publication"));
        assertEquals("t", scalar("SELECT complete FROM recipe_catalog_publication"));
        assertEquals(1, detailRequests());

        // Pre-existing complete publication without a stored build (state before V19 data): one reload.
        exec("UPDATE recipe_catalog_publication SET game_build = NULL");
        urls.clear();
        assertTrue(RecipeSync.syncAllRecipesGlobalSafe());
        assertEquals(1, detailRequests());

        urls.clear();
        assertFalse(RecipeSync.syncAllRecipesGlobalSafe());
        assertEquals(0, detailRequests());
        assertEquals(1, urls.stream().filter(u -> u.equals(RecipeSync.BUILD_URL)).count(), "one build request per run");
    }

    @Test
    void sameIdsNewBuild_reloadsDetailsAndPublishesChangedIngredient() throws Exception {
        RecipeSync.syncAllRecipesGlobalSafe();
        assertEquals("500", scalar("SELECT item_id FROM recipe_ingredients WHERE recipe_id = 1"));

        ingredient = 600;
        urls.clear();
        assertFalse(RecipeSync.syncAllRecipesGlobalSafe(), "same build: changed ingredient stays unnoticed");
        assertEquals(0, detailRequests());

        build.set(101);
        assertTrue(RecipeSync.syncAllRecipesGlobalSafe());
        assertEquals(1, detailRequests());
        assertEquals("600", scalar("SELECT item_id FROM recipe_ingredients WHERE recipe_id = 1"));
        assertEquals("101", scalar("SELECT game_build FROM recipe_catalog_publication"));
    }

    @Test
    void reloadFailingHalfway_keepsStoredBuild_andNextRunReloads() throws Exception {
        RecipeSync.syncAllRecipesGlobalSafe();
        build.set(101);
        ingredient = 600;
        failDetailFrom = 1;
        assertThrows(java.io.IOException.class, RecipeSync::syncAllRecipesGlobalSafe);
        assertEquals("100", scalar("SELECT game_build FROM recipe_catalog_publication"));

        failDetailFrom = Integer.MAX_VALUE;
        urls.clear();
        assertTrue(RecipeSync.syncAllRecipesGlobalSafe());
        assertEquals(1, detailRequests());
        assertEquals("101", scalar("SELECT game_build FROM recipe_catalog_publication"));
    }

    @Test
    void buildEndpointFailing_fallsBackToIdListComparisonAndNeverFailsSync() throws Exception {
        RecipeSync.syncAllRecipesGlobalSafe();
        for (Object bad : new Object[] {new java.io.IOException("HTTP 500 secret-body"), "{\"id\":\"x\"}", "[]", "{}"}) {
            build.set(bad);
            urls.clear();
            assertFalse(RecipeSync.syncAllRecipesGlobalSafe(), "unchanged ids: today's early return");
            assertEquals(0, detailRequests());
            assertEquals("100", scalar("SELECT game_build FROM recipe_catalog_publication"));
        }
        // Changed id list with a failing build check still reloads and keeps the stored build.
        exec("DELETE FROM recipes WHERE recipe_id = 3");
        build.set(new java.io.IOException("down"));
        assertTrue(RecipeSync.syncAllRecipesGlobalSafe());
        assertEquals("3", scalar("SELECT count(*) FROM recipes"));
        assertEquals("100", scalar("SELECT game_build FROM recipe_catalog_publication"));
    }

    @Test
    void fullOperation_storesTheBuild_soFollowingPeriodicRunDoesNotReload() throws Exception {
        build.set(205);
        RecipeSync.syncAllRecipesFull(TaskDeadline.start());
        assertEquals("205", scalar("SELECT game_build FROM recipe_catalog_publication"));
        urls.clear();
        assertFalse(RecipeSync.syncAllRecipesGlobalSafe());
        assertEquals(0, detailRequests());
    }

    private void exec(String sql) throws Exception { try (Statement st = admin.createStatement()) { st.execute(sql); } }
}
