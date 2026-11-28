package repo;

import craft.CraftingGraph;
import craft.Ingredient;
import craft.Recipe;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * STORY-COV-003: current read/parse and rebuild-failure behaviour of {@link CraftingGraphCache}
 * with test-owned temporary cache files and deterministic in-memory repositories (no database).
 *
 * <p>Cold snapshots are validated against their source publication; warm snapshots remain
 * invalidation-driven. Corrupt cache files are rebuilt from the database.
 */
class CraftingGraphCacheFailureBoundaryTest {

    @TempDir Path dir;
    private Path cacheFile;
    private String previousCachePath;

    private final List<Recipe> recipes = new ArrayList<>();
    private final Map<Integer, String> names = new HashMap<>();
    private SQLException recipeFailure;
    private int databaseRecipeReads;
    private int snapshotRecipeReads;
    private int itemNameReads;
    private String publication = "initial";
    private int publicationReads;

    private final RecipeRepository recipeRepo = new RecipeRepository() {
        @Override public List<Recipe> loadAllRecipes() throws SQLException {
            databaseRecipeReads++;
            if (recipeFailure != null) throw recipeFailure;
            return List.copyOf(recipes);
        }
        @Override public List<Recipe> loadAllRecipes(Connection con) {
            snapshotRecipeReads++;
            return List.copyOf(recipes);
        }
        @Override public int countRecipes() { return recipes.size(); }
        @Override public String publicationKey() { publicationReads++; return publication; }
        @Override public int countRecipeCurrencyRequirements() {
            return recipes.stream().mapToInt(r -> r.currencies.size()).sum();
        }
        @Override public int countRecipeIngredients() {
            return recipes.stream().mapToInt(r -> r.ingredients.size()).sum();
        }
    };

    private final ItemRepository itemRepo = new ItemRepository() {
        @Override public Map<Integer, ItemInfo> loadItems(Set<Integer> ids) { itemNameReads++; return infos(ids); }
        @Override public Map<Integer, ItemInfo> loadItems(Connection con, Set<Integer> ids) { return infos(ids); }
        private Map<Integer, ItemInfo> infos(Set<Integer> ids) {
            Map<Integer, ItemInfo> out = new HashMap<>();
            for (int id : ids) {
                if (names.containsKey(id)) out.put(id, new ItemInfo(id, names.get(id), null));
            }
            return out;
        }
    };

    @BeforeEach
    void pointCacheAtOwnedTempFile() {
        previousCachePath = System.getProperty(CraftingGraphCache.TEST_CACHE_FILE_PROPERTY);
        cacheFile = dir.resolve("graph-cache.json");
        System.setProperty(CraftingGraphCache.TEST_CACHE_FILE_PROPERTY, cacheFile.toString());
        recipes.add(new Recipe(1, 20, 2, 0, "Cook", List.of(new Ingredient(10, 3))));
        names.put(10, "Cabbage");
        names.put(20, "Soup");
    }

    @AfterEach
    void restoreCachePath() {
        if (previousCachePath == null) System.clearProperty(CraftingGraphCache.TEST_CACHE_FILE_PROPERTY);
        else System.setProperty(CraftingGraphCache.TEST_CACHE_FILE_PROPERTY, previousCachePath);
    }

    private CraftingGraphCache cache() { return new CraftingGraphCache(recipeRepo, itemRepo); }

    private static void assertSoupGraph(CraftingGraph graph) {
        assertEquals(1, graph.getRecipes().size());
        Recipe r = graph.getRecipes().get(0);
        assertEquals(1, r.recipeId);
        assertEquals(20, r.outputItemId);
        assertEquals(2, r.outputCount);
        assertEquals("Cook", r.disciplinesText);
        assertEquals(1, r.ingredients.size());
        assertEquals(10, r.ingredients.get(0).itemId);
        assertEquals(3, r.ingredients.get(0).count);
        assertEquals("Soup", graph.getItemNames().get(20));
        assertEquals("Cabbage", graph.getItemNames().get(10));
    }

    @Test
    void absentCacheFileIsRebuiltFromRepositoriesAndWrittenWithItsKey() throws Exception {
        assertFalse(Files.exists(cacheFile));

        CraftingGraph graph = cache().load();

        assertSoupGraph(graph);
        String json = Files.readString(cacheFile);
        assertTrue(json.contains("\"cacheKey\" : \"recipes=1;ingredients=1;currencies=0;publication=initial\""), json);
        try (Stream<Path> left = Files.list(dir)) {
            assertEquals(List.of(cacheFile), left.toList(), "no temporary file may be left beside the cache");
        }
    }

    @Test
    void unchangedPublicationReadsDiskWithoutReloadingGraphDataAndMapsEveryField() throws Exception {
        cache().rebuild();
        databaseRecipeReads = 0;
        itemNameReads = 0;

        CraftingGraph fromDisk = cache().load();

        assertSoupGraph(fromDisk);
        assertEquals(0, databaseRecipeReads);
        assertEquals(0, itemNameReads);
    }

    @Test
    void storedCacheIsRebuiltWhenSourceCountsChange() throws Exception {
        cache().rebuild();
        recipes.add(new Recipe(2, 30, 1, 0, "", List.of()));

        assertEquals(2, cache().load().getRecipes().size());
    }

    @Test
    void newPublicationRebuildsModernDiskSnapshotWithUnchangedRowCounts() throws Exception {
        recipes.set(0, new Recipe(1, 20, 2, 0, "Cook", List.of(new Ingredient(10, 3)),
                List.of(new craft.CurrencyRequirement(61, 30))));
        CraftingGraphCache warm = cache();
        CraftingGraph first = warm.load();
        int metadataReads = publicationReads;
        recipes.set(0, new Recipe(1, 20, 2, 0, "Cook", List.of(new Ingredient(10, 3)),
                List.of(new craft.CurrencyRequirement(50, 60))));
        publication = "next";

        assertSame(first, warm.load(), "warm readers still follow explicit invalidation");
        assertEquals(metadataReads, publicationReads, "no extra source query on the warm fast path");
        assertEquals(List.of(new craft.CurrencyRequirement(50, 60)),
                cache().load().getRecipes().get(0).currencies,
                "a restart after publication cannot keep the old currency id or quantity");
    }

    @Test
    void cacheWithoutItemNamesLoadsThemFromItemsAndRewritesTheFile() throws Exception {
        Files.writeString(cacheFile, """
                {"cacheKey":"x","generatedAt":1,"recipes":[
                  {"recipeId":1,"outputItemId":20,"outputCount":2,"minRating":0,"disciplinesText":"Cook",
                   "ingredients":[{"itemId":10,"count":3}]}]}
                """);
        names.remove(20);   // an item with no stored name contributes no entry

        CraftingGraph graph = cache().load();

        assertEquals("Cabbage", graph.getItemNames().get(10));
        assertFalse(graph.getItemNames().containsKey(20));
        assertEquals(1, itemNameReads);
        String rewritten = Files.readString(cacheFile);
        assertTrue(rewritten.contains("Cabbage"), rewritten);
    }

    @Test
    void secondLoadReturnsTheSameSnapshotAndInvalidateDropsIt() throws Exception {
        CraftingGraphCache cache = cache();
        CraftingGraph first = cache.load();
        assertSame(first, cache.load());

        cache.invalidate();
        CraftingGraph rebuilt = cache.load();

        assertNotSame(first, rebuilt);
        assertEquals(2, databaseRecipeReads, "initial build plus the rebuild after invalidate");
    }


    @Test
    void invalidJsonIsRebuilt() throws Exception { assertRecovers("{ this is not json"); }

    @Test
    void truncatedJsonIsRebuilt() throws Exception {
        cache().rebuild();
        databaseRecipeReads = 0;
        String full = Files.readString(cacheFile);
        assertRecovers(full.substring(0, full.length() / 2));
    }

    @Test
    void emptyFileIsRebuilt() throws Exception { assertRecovers(""); }

    @Test
    void jsonNullFileIsRebuilt() throws Exception { assertRecovers("null"); }

    @Test
    void structurallyWrongDocumentIsRebuilt() throws Exception {
        for (String content : List.of("[1,2]", "{\"recipes\":[null]}",
                "{\"schemaVersion\":" + CraftingGraphDto.CURRENT_SCHEMA_VERSION + ",\"recipes\":[{\"recipeId\":1}]}",
                "{\"schemaVersion\":" + CraftingGraphDto.CURRENT_SCHEMA_VERSION + ",\"recipes\":[{\"ingredients\":[null]}]}")) {
            assertRecovers(content);
            databaseRecipeReads = 0;
        }
    }

    private void assertRecovers(String content) throws Exception {
        Files.writeString(cacheFile, content);
        List<java.util.logging.LogRecord> records = new ArrayList<>();
        java.util.logging.Handler handler = new java.util.logging.Handler() {
            @Override public void publish(java.util.logging.LogRecord r) { records.add(r); }
            @Override public void flush() { }
            @Override public void close() { }
        };
        java.util.logging.Logger log = java.util.logging.Logger.getLogger(CraftingGraphCache.class.getName());
        log.addHandler(handler);
        try {
            CraftingGraphCache cache = cache();
            CraftingGraph graph = cache.load();
            assertSoupGraph(graph);
            assertEquals(1, databaseRecipeReads);
            assertSame(graph, cache.load(), "second load is served from the cache");
            assertEquals(1, databaseRecipeReads, "no second rebuild");
            assertSoupGraph(cache().load());   // fresh instance reads the repaired file
            assertEquals(1, databaseRecipeReads, "the file on disk is valid again");
        } finally {
            log.removeHandler(handler);
        }
        assertEquals(1, records.size());
        assertEquals(java.util.logging.Level.WARNING, records.get(0).getLevel());
        assertTrue(records.get(0).getMessage().contains(cacheFile.toString()), records.get(0).getMessage());
        assertFalse(records.get(0).getMessage().contains("this is not json"), "no file content in the log");
    }

    @Test
    void ioErrorThatIsNotCorruptContentStillPropagates() throws Exception {
        Files.createDirectory(cacheFile);   // exists but cannot be read as a file

        assertThrows(IOException.class, () -> cache().load());
        assertEquals(0, databaseRecipeReads);
    }

    @Test
    void failedRebuildPropagatesAndLeavesTheExistingCacheFileUntouched() throws Exception {
        CraftingGraphCache cache = cache();
        cache.rebuild();
        String before = Files.readString(cacheFile);
        recipeFailure = new SQLException("database unavailable");
        cache.invalidate();

        SQLException thrown = assertThrows(SQLException.class, cache::load);

        assertEquals("database unavailable", thrown.getMessage());
        assertEquals(before, Files.readString(cacheFile));
        // still invalidated: the next load tries the database again and succeeds once it is back
        recipeFailure = null;
        assertSoupGraph(cache.load());
    }

    @Test
    void unwritableCacheLocationFailsTheRebuildAndLeavesNoTemporaryFile() throws Exception {
        Path blocker = Files.writeString(dir.resolve("blocker"), "a regular file, not a directory");
        System.setProperty(CraftingGraphCache.TEST_CACHE_FILE_PROPERTY, blocker.resolve("graph.json").toString());

        assertThrows(IOException.class, () -> cache().load());

        try (Stream<Path> left = Files.list(dir)) {
            assertEquals(List.of(blocker), left.filter(p -> !p.equals(cacheFile)).toList());
        }
    }

    @Test
    void blankCachePathOverrideFallsBackToTheDefaultFileName() throws Exception {
        System.setProperty(CraftingGraphCache.TEST_CACHE_FILE_PROPERTY, "  ");
        Path defaultFile = Path.of("crafting_graph_cache.json").toAbsolutePath();
        org.junit.jupiter.api.Assumptions.assumeFalse(Files.exists(defaultFile),
                "refusing to touch a pre-existing working-directory cache");
        // The default location is not test-owned: prove only that a failing rebuild never reaches
        // the temp directory, by making the database read fail before anything is written.
        recipeFailure = new SQLException("stop before writing");
        CraftingGraphCache cache = cache();
        cache.invalidate();

        assertThrows(SQLException.class, cache::load);

        assertFalse(Files.exists(defaultFile));
        assertFalse(Files.exists(cacheFile));
    }

    @Test
    void snapshotLoadReadsThroughTheGivenConnectionAndNeverTouchesTheSharedCache() throws Exception {
        CraftingGraphCache cache = cache();

        CraftingGraph snapshot = cache.loadForSnapshot(fakeConnection());

        assertSoupGraph(snapshot);
        assertEquals(1, snapshotRecipeReads);
        assertEquals(0, databaseRecipeReads);
        assertFalse(Files.exists(cacheFile), "a pinned-snapshot read must not publish the shared cache");
    }

    @Test
    void snapshotLoadWithoutConnectionIsTheSharedCachedGraph() throws Exception {
        CraftingGraphCache cache = cache();
        assertSame(cache.load(), cache.loadForSnapshot(null));
    }

    /** The overridden repositories ignore the connection; only identity matters for the snapshot path. */
    private static Connection fakeConnection() {
        return (Connection) java.lang.reflect.Proxy.newProxyInstance(
                Connection.class.getClassLoader(), new Class<?>[] {Connection.class},
                (proxy, method, args) -> { throw new UnsupportedOperationException(method.getName()); });
    }
}
