package repo;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import craft.CraftingGraph;
import craft.Ingredient;
import craft.Recipe;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Persistence-backed cache of the crafting graph, mapping cached JSON rows into the independent
 * {@code craft.Recipe}/{@code craft.Ingredient} domain types: this class - not {@code craft.*} -
 * owns both the database load and the on-disk cache (de)serialization boundary. The persisted
 * {@link CraftingGraphDto} shape is distinct from the in-memory {@link CraftingGraph} indexes.
 */
public class CraftingGraphCache {

    private static final String CACHE_FILE = "crafting_graph_cache.json";

    /**
     * Optional system property letting tests (and fixture-backed runs) point the cache at a fresh,
     * per-run temp file instead of the real (possibly large, stale, or absent) {@value #CACHE_FILE}
     * in the working directory. Unset in normal/production use, so behavior is unchanged.
     */
    public static final String TEST_CACHE_FILE_PROPERTY = "gw2tool.test.craftingGraphCacheFile";

    private static final Logger LOG = Logger.getLogger(CraftingGraphCache.class.getName());

    private final ObjectMapper mapper = new ObjectMapper();
    private final RecipeRepository recipeRepo;
    private final ItemRepository itemRepo;
    private volatile CraftingGraph cachedGraph;
    private volatile boolean invalidated;

    public CraftingGraphCache(RecipeRepository recipeRepo) {
        this(recipeRepo, new ItemRepository());
    }

    public CraftingGraphCache(RecipeRepository recipeRepo, ItemRepository itemRepo) {
        this.recipeRepo = recipeRepo;
        this.itemRepo = itemRepo;
    }

    private static String cacheFilePath() {
        String override = System.getProperty(TEST_CACHE_FILE_PROPERTY);
        return (override != null && !override.isBlank()) ? override : CACHE_FILE;
    }

    public CraftingGraph load() throws IOException, SQLException {
        CraftingGraph snapshot = cachedGraph;
        if (snapshot != null && !invalidated) return snapshot;
        synchronized (this) {
            snapshot = cachedGraph;
            if (snapshot != null && !invalidated) return snapshot;
            if (invalidated) return rebuild();
            File file = new File(cacheFilePath());
            if (!file.exists()) return rebuild();

            CraftingGraphDto dto;
            try {
                dto = mapper.readValue(file, CraftingGraphDto.class);
            } catch (JsonProcessingException corrupt) {
                return rebuildCorrupt(file, corrupt.getClass().getSimpleName());
            }
            if (dto == null) return rebuildCorrupt(file, "JSON null content");
            if (dto.recipes != null && dto.recipes.stream().anyMatch(r -> r == null || r.ingredients == null
                    || r.ingredients.contains(null) || (r.currencies != null && r.currencies.contains(null)))) {
                return rebuildCorrupt(file, "malformed recipe entries");
            }
            // A snapshot from before currency-aware recipes cannot say whether a recipe has currency costs:
            // absence is not "none". The cache is disposable, so rebuild it from the database.
            if (dto.schemaVersion != CraftingGraphDto.CURRENT_SCHEMA_VERSION || dto.recipes == null
                    || dto.recipes.stream().anyMatch(r -> r.currencies == null)
                    || !buildCacheKeyFromDb().equals(dto.cacheKey)) {
                return rebuild();
            }
            Map<Integer, String> names = dto.itemNames;
            if (names == null || names.isEmpty()) {
                names = loadItemNames(dto.recipes);
                dto.itemNames = names;
                writeAtomically(file.toPath(), dto);
            }
            snapshot = fromDto(dto, names);
            cachedGraph = snapshot;
            return snapshot;
        }
    }

    /** The cache file is disposable: unreadable content is rebuilt from the database, with one warning. */
    private CraftingGraph rebuildCorrupt(File file, String problem) throws IOException, SQLException {
        LOG.warning("Crafting graph cache file " + file.getAbsolutePath()
                + " is corrupt (" + problem + "); rebuilding it from the database");
        return rebuild();
    }

    /**
     * The full recipe graph as seen by a caller-pinned (REPEATABLE READ) connection. A null connection
     * is the shared cached graph. Otherwise the graph is read through that connection and is neither
     * taken from nor stored in the shared cache, so a concurrent global recipe refresh cannot mix a
     * newer graph with the older visible-recipe rows the same snapshot already read.
     */
    public CraftingGraph loadForSnapshot(Connection con) throws IOException, SQLException {
        if (con == null) return load();
        List<Recipe> recipes = recipeRepo.loadAllRecipes(con);
        Set<Integer> itemIds = referencedItemIds(recipes);
        Map<Integer, String> itemNames = new java.util.HashMap<>();
        itemRepo.loadItems(con, itemIds).forEach((itemId, item) -> {
            if (item.name != null) itemNames.put(itemId, item.name);
        });
        return CraftingGraph.adoptingItemNames(recipes, itemNames);
    }

    private static Set<Integer> referencedItemIds(List<Recipe> recipes) {
        Set<Integer> itemIds = new java.util.HashSet<>();
        for (Recipe recipe : recipes) {
            itemIds.add(recipe.outputItemId);
            recipe.ingredients.forEach(ingredient -> itemIds.add(ingredient.itemId));
        }
        return itemIds;
    }

    public synchronized CraftingGraph rebuild() throws IOException, SQLException {
        File file = new File(cacheFilePath());
        // Capture identity before data reads: a concurrent publication must not stamp older data
        // with its newer identity. Normal invalidation still handles the warm in-memory graph.
        String key = buildCacheKeyFromDb();
        List<Recipe> recipes = recipeRepo.loadAllRecipes();
        Set<Integer> itemIds = referencedItemIds(recipes);
        Map<Integer, String> itemNames = new java.util.HashMap<>();
        itemRepo.loadItems(itemIds).forEach((itemId, item) -> {
            if (item.name != null) itemNames.put(itemId, item.name);
        });
        CraftingGraph graph = new CraftingGraph(recipes, itemNames);

        CraftingGraphDto dto = toDto(graph);
        dto.schemaVersion = CraftingGraphDto.CURRENT_SCHEMA_VERSION;
        dto.cacheKey = key;
        dto.generatedAt = System.currentTimeMillis();

        writeAtomically(file.toPath(), dto);
        cachedGraph = graph;
        invalidated = false;

        System.out.println("Crafting graph cache rebuilt: " + file.getAbsolutePath());

        return graph;
    }

    /**
     * Full-catalog-task rebuild: same graph and cache file as {@link #rebuild()}, but every query runs
     * on one caller-owned read transaction whose statements are limited by {@code SET LOCAL
     * statement_timeout} to the remaining task budget (re-applied before each phase), with deadline
     * checks before each phase and before publishing. Nothing is published unless the whole
     * rebuild finished inside the budget; on failure the caller leaves the cache invalidated.
     * Ordinary {@link #load()}/{@link #rebuild()} are unchanged.
     */
    public synchronized CraftingGraph rebuild(api.TaskDeadline deadline) throws IOException, SQLException, InterruptedException {
        File file = new File(cacheFilePath());
        CraftingGraph graph;
        String key;
        try (Connection con = Db.open()) {
            boolean auto = con.getAutoCommit();
            con.setAutoCommit(false);
            try {
                deadline.check();
                deadline.limitTransaction(con);
                key = "recipes=" + count(con, "recipes") + ";ingredients=" + count(con, "recipe_ingredients")
                        + ";currencies=" + count(con, "recipe_non_item_requirements")
                        + ";publication=" + recipeRepo.publicationKey(con);
                List<Recipe> recipes = recipeRepo.loadAllRecipes(con);
                Set<Integer> itemIds = referencedItemIds(recipes);
                deadline.check();
                deadline.limitTransaction(con);
                Map<Integer, String> itemNames = new java.util.HashMap<>();
                itemRepo.loadItems(con, itemIds).forEach((itemId, item) -> {
                    if (item.name != null) itemNames.put(itemId, item.name);
                });
                deadline.check();
                deadline.limitTransaction(con);
                graph = new CraftingGraph(recipes, itemNames);
            } finally {
                try { con.rollback(); } finally { con.setAutoCommit(auto); }
            }
        }
        deadline.check();
        CraftingGraphDto dto = toDto(graph);
        dto.schemaVersion = CraftingGraphDto.CURRENT_SCHEMA_VERSION;
        dto.cacheKey = key;
        dto.generatedAt = System.currentTimeMillis();
        writeAtomically(file.toPath(), dto);
        deadline.check();
        cachedGraph = graph;
        invalidated = false;
        return graph;
    }

    private static int count(Connection con, String table) throws SQLException {
        try (var ps = con.prepareStatement("SELECT COUNT(*) FROM " + table); var rs = ps.executeQuery()) {
            rs.next();
            return rs.getInt(1);
        }
    }

    /** Marks the persisted and in-memory catalog snapshot stale after recipe synchronization. */
    public synchronized void invalidate() {
        invalidated = true;
        cachedGraph = null;
    }

    private String buildCacheKeyFromDb() throws SQLException {
        int recipeCount = recipeRepo.countRecipes();
        int ingredientCount = recipeRepo.countRecipeIngredients();
        return "recipes=" + recipeCount + ";ingredients=" + ingredientCount
                + ";currencies=" + recipeRepo.countRecipeCurrencyRequirements()
                + ";publication=" + recipeRepo.publicationKey();
    }

    private CraftingGraph fromDto(CraftingGraphDto dto, Map<Integer, String> itemNames) {
        List<Recipe> recipes = new ArrayList<>();

        for (CraftingGraphDto.RecipeDto r : dto.recipes) {
            List<Ingredient> ingredients = new ArrayList<>();

            for (CraftingGraphDto.IngredientDto ing : r.ingredients) {
                ingredients.add(new Ingredient(
                        ing.itemId,
                        ing.count
                ));
            }

            List<craft.CurrencyRequirement> currencies = new ArrayList<>();
            for (CraftingGraphDto.IngredientDto cur : r.currencies) {
                currencies.add(new craft.CurrencyRequirement(cur.itemId, cur.count));
            }

            recipes.add(new Recipe(
                    r.recipeId,
                    r.outputItemId,
                    r.outputCount,
                    r.minRating,
                    r.disciplinesText,
                    ingredients,
                    currencies
            ));
        }

        return new CraftingGraph(recipes, itemNames);
    }

    private CraftingGraphDto toDto(CraftingGraph graph) {
        CraftingGraphDto dto = new CraftingGraphDto();
        dto.recipes = new ArrayList<>();
        dto.itemNames = graph.getItemNames();

        for (Recipe r : graph.getRecipes()) {
            CraftingGraphDto.RecipeDto rd = new CraftingGraphDto.RecipeDto();
            rd.recipeId = r.recipeId;
            rd.outputItemId = r.outputItemId;
            rd.outputCount = r.outputCount;
            rd.minRating = r.minRating;
            rd.disciplinesText = r.disciplinesText;

            rd.ingredients = new ArrayList<>();

            for (Ingredient ing : r.ingredients) {
                CraftingGraphDto.IngredientDto id = new CraftingGraphDto.IngredientDto();
                id.itemId = ing.itemId;
                id.count = ing.count;
                rd.ingredients.add(id);
            }

            rd.currencies = new ArrayList<>();
            for (craft.CurrencyRequirement cur : r.currencies) {
                CraftingGraphDto.IngredientDto cd = new CraftingGraphDto.IngredientDto();
                cd.itemId = cur.currencyId(); // field reused as the currency id of this separate list
                cd.count = cur.count();
                rd.currencies.add(cd);
            }

            dto.recipes.add(rd);
        }

        return dto;
    }

    private Map<Integer, String> loadItemNames(List<CraftingGraphDto.RecipeDto> recipes) throws SQLException {
        Set<Integer> itemIds = new java.util.HashSet<>();
        for (CraftingGraphDto.RecipeDto recipe : recipes) {
            itemIds.add(recipe.outputItemId);
            if (recipe.ingredients != null) recipe.ingredients.forEach(ingredient -> itemIds.add(ingredient.itemId));
        }
        Map<Integer, String> names = new java.util.HashMap<>();
        itemRepo.loadItems(itemIds).forEach((itemId, item) -> {
            if (item.name != null) names.put(itemId, item.name);
        });
        return names;
    }

    private void writeAtomically(Path destination, CraftingGraphDto dto) throws IOException {
        Path absolute = destination.toAbsolutePath();
        Path parent = absolute.getParent();
        if (parent != null) Files.createDirectories(parent);
        Path temporary = Files.createTempFile(parent, absolute.getFileName().toString(), ".tmp");
        try {
            mapper.writerWithDefaultPrettyPrinter().writeValue(temporary.toFile(), dto);
            try {
                Files.move(temporary, absolute, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, absolute, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
