package repo;

import craft.Recipe;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Layer 2 PostgreSQL integration test (docs/TEST_STRATEGY.md §31.2) for
 * {@link RecipeRepository#loadRecipes(Connection, model.AccountScope, String)}: the account/character unlock
 * {@code UNION}, the {@code discipline = ANY(r.disciplines)} filter, the {@code NULL}/empty
 * {@code disciplines} fallback, and ingredient-to-recipe attachment.
 *
 * Runs against a disposable, uniquely-named schema on the local Postgres server, following the
 * same pattern as {@link InventoryRepositoryOwnedInventoryTest}/{@link InventoryRepositoryBoundMaterialTest}
 * (STORY-TEST-002/STORY-DOM-011).
 */
class RecipeRepositoryTest {

    private static final model.AccountScope A = model.AccountScope.of("10000000-0000-0000-0000-00000000000a");

    private final String schema = "test_recipe_" + UUID.randomUUID().toString().replace("-", "");
    private Connection con;

    @BeforeEach
    void createIsolatedSchema() throws Exception {
        con = DriverManager.getConnection(
                EnvConfig.require("DATABASE_URL"),
                EnvConfig.require("DATABASE_USER"),
                EnvConfig.require("DATABASE_PASSWORD"));

        try (Statement st = con.createStatement()) {
            st.execute("CREATE SCHEMA " + schema);
        }
        Flyway.configure()
                .dataSource(EnvConfig.require("DATABASE_URL"), EnvConfig.require("DATABASE_USER"),
                        EnvConfig.require("DATABASE_PASSWORD"))
                .schemas(schema).defaultSchema(schema)
                .locations("classpath:db/migration").load().migrate();
        con.setSchema(schema);

        // recipes and ingredients reference cached items; account A owns every knowledge row below
        try (Statement st = con.createStatement()) {
            st.execute("INSERT INTO items (item_id, name) SELECT g, 'Item ' || g FROM generate_series(1, 5000) g");
            st.execute("INSERT INTO account_registry (account_id) VALUES ('10000000-0000-0000-0000-00000000000a')");
        }
    }

    @AfterEach
    void dropIsolatedSchema() throws Exception {
        if (con == null) return;
        try (Statement st = con.createStatement()) {
            st.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        } finally {
            con.close();
        }
    }

    @Test
    void loadRecipes_returnsRecipeUnlockedOnlyViaAccountRecipes() throws Exception {
        try (Statement st = con.createStatement()) {
            st.execute("""
                INSERT INTO recipes (recipe_id, output_item_id, output_item_count, min_rating, disciplines)
                VALUES (1, 100, 1, 0, ARRAY['Chef'])
                """);
            st.execute("INSERT INTO account_recipes (account_id, recipe_id) SELECT '10000000-0000-0000-0000-00000000000a', v FROM (VALUES (1)) t(v)");
        }

        List<Recipe> recipes = new RecipeRepository().loadRecipes(con, A, "All");

        assertEquals(1, recipes.size());
        assertEquals(1, recipes.get(0).recipeId);
    }

    @Test
    void loadRecipes_returnsRecipeUnlockedOnlyViaCharacterRecipes() throws Exception {
        try (Statement st = con.createStatement()) {
            st.execute("""
                INSERT INTO recipes (recipe_id, output_item_id, output_item_count, min_rating, disciplines)
                VALUES (2, 200, 1, 0, ARRAY['Chef'])
                """);
            st.execute("INSERT INTO characters (account_id, character_id, name) SELECT '10000000-0000-0000-0000-00000000000a', c, n FROM (VALUES (1, 'Test Character')) t(c, n)");
            st.execute("INSERT INTO character_recipes (account_id, character_id, recipe_id) SELECT '10000000-0000-0000-0000-00000000000a', c, r FROM (VALUES (1, 2)) t(c, r)");
        }

        List<Recipe> recipes = new RecipeRepository().loadRecipes(con, A, "All");

        assertEquals(1, recipes.size());
        assertEquals(2, recipes.get(0).recipeId);
    }

    @Test
    void loadRecipes_excludesRecipeUnlockedByNeitherAccountNorCharacter() throws Exception {
        try (Statement st = con.createStatement()) {
            st.execute("""
                INSERT INTO recipes (recipe_id, output_item_id, output_item_count, min_rating, disciplines)
                VALUES (3, 300, 1, 0, ARRAY['Chef'])
                """);
        }

        List<Recipe> recipes = new RecipeRepository().loadRecipes(con, A, "All");

        assertTrue(recipes.isEmpty());
    }

    @Test
    void loadRecipes_disciplineFilter_includesMatchingAndExcludesNonMatchingDiscipline() throws Exception {
        try (Statement st = con.createStatement()) {
            st.execute("""
                INSERT INTO recipes (recipe_id, output_item_id, output_item_count, min_rating, disciplines)
                VALUES (4, 400, 1, 0, ARRAY['Chef', 'Artificer'])
                """);
            st.execute("""
                INSERT INTO recipes (recipe_id, output_item_id, output_item_count, min_rating, disciplines)
                VALUES (5, 500, 1, 0, ARRAY['Tailor'])
                """);
            st.execute("INSERT INTO account_recipes (account_id, recipe_id) SELECT '10000000-0000-0000-0000-00000000000a', v FROM (VALUES (4), (5)) t(v)");
        }

        List<Recipe> chefRecipes = new RecipeRepository().loadRecipes(con, A, "Chef");

        assertEquals(1, chefRecipes.size());
        assertEquals(4, chefRecipes.get(0).recipeId);
    }

    @Test
    void loadRecipes_nullDisciplines_producesEmptyDisciplinesTextInsteadOfFailing() throws Exception {
        try (Statement st = con.createStatement()) {
            st.execute("""
                INSERT INTO recipes (recipe_id, output_item_id, output_item_count, min_rating, disciplines)
                VALUES (6, 600, 1, 0, NULL)
                """);
            st.execute("INSERT INTO account_recipes (account_id, recipe_id) SELECT '10000000-0000-0000-0000-00000000000a', v FROM (VALUES (6)) t(v)");
        }

        List<Recipe> recipes = new RecipeRepository().loadRecipes(con, A, "All");

        assertEquals(1, recipes.size());
        assertEquals("", recipes.get(0).disciplinesText);
    }

    @Test
    void loadRecipes_emptyDisciplines_producesEmptyDisciplinesTextAndIsExcludedByDisciplineFilter() throws Exception {
        try (Statement st = con.createStatement()) {
            st.execute("""
                INSERT INTO recipes (recipe_id, output_item_id, output_item_count, min_rating, disciplines)
                VALUES (7, 700, 1, 0, ARRAY[]::TEXT[])
                """);
            st.execute("INSERT INTO account_recipes (account_id, recipe_id) SELECT '10000000-0000-0000-0000-00000000000a', v FROM (VALUES (7)) t(v)");
        }

        List<Recipe> allRecipes = new RecipeRepository().loadRecipes(con, A, "All");
        assertEquals(1, allRecipes.size());
        assertEquals("", allRecipes.get(0).disciplinesText);

        List<Recipe> chefRecipes = new RecipeRepository().loadRecipes(con, A, "Chef");
        assertTrue(chefRecipes.isEmpty());
    }

    @Test
    void loadRecipes_attachesIngredientsToOwningRecipeOnly_includingZeroIngredientRecipe() throws Exception {
        try (Statement st = con.createStatement()) {
            st.execute("""
                INSERT INTO recipes (recipe_id, output_item_id, output_item_count, min_rating, disciplines)
                VALUES (8, 800, 1, 0, ARRAY['Chef']),
                       (9, 900, 1, 0, ARRAY['Chef']),
                       (10, 1000, 1, 0, ARRAY['Chef'])
                """);
            st.execute("INSERT INTO account_recipes (account_id, recipe_id) SELECT '10000000-0000-0000-0000-00000000000a', v FROM (VALUES (8), (9), (10)) t(v)");

            // Recipe 8 has two ingredients, recipe 9 has one distinct ingredient, recipe 10 has none.
            st.execute("INSERT INTO recipe_ingredients (recipe_id, item_id, count) VALUES (8, 1, 2), (8, 2, 3)");
            st.execute("INSERT INTO recipe_ingredients (recipe_id, item_id, count) VALUES (9, 5, 1)");
        }

        List<Recipe> recipes = new RecipeRepository().loadRecipes(con, A, "All");
        assertEquals(3, recipes.size());

        Recipe recipe8 = recipes.stream().filter(r -> r.recipeId == 8).findFirst().orElseThrow();
        Recipe recipe9 = recipes.stream().filter(r -> r.recipeId == 9).findFirst().orElseThrow();
        Recipe recipe10 = recipes.stream().filter(r -> r.recipeId == 10).findFirst().orElseThrow();

        assertEquals(2, recipe8.ingredients.size());
        assertTrue(recipe8.ingredients.stream().anyMatch(i -> i.itemId == 1 && i.count == 2));
        assertTrue(recipe8.ingredients.stream().anyMatch(i -> i.itemId == 2 && i.count == 3));

        assertEquals(1, recipe9.ingredients.size());
        assertEquals(5, recipe9.ingredients.get(0).itemId);

        assertTrue(recipe10.ingredients.isEmpty());
    }

    @Test
    void loadAllRecipes_ignoresUnlockStatus_returningEveryRecipeRegardlessOfAccountOrCharacterUnlock() throws Exception {
        try (Statement st = con.createStatement()) {
            st.execute("""
                INSERT INTO recipes (recipe_id, output_item_id, output_item_count, min_rating, disciplines)
                VALUES (11, 1100, 1, 0, ARRAY['Chef'])
                """);
        }

        List<Recipe> recipes = new RecipeRepository().loadAllRecipes(con);

        assertEquals(1, recipes.size());
        assertEquals(11, recipes.get(0).recipeId);
    }

    // --- STORY-DOM-018: RecipeKnowledgePolicy wiring ---------------------------------------

    @Test
    void loadRecipesForCharacter_knownViaAccountRecipes_isIncluded() throws Exception {
        try (Statement st = con.createStatement()) {
            st.execute("""
                INSERT INTO recipes (recipe_id, output_item_id, output_item_count, min_rating, disciplines)
                VALUES (20, 2000, 1, 0, ARRAY['Chef'])
                """);
            st.execute("INSERT INTO account_recipes (account_id, recipe_id) SELECT '10000000-0000-0000-0000-00000000000a', v FROM (VALUES (20)) t(v)");
            st.execute("INSERT INTO characters (account_id, character_id, name) SELECT '10000000-0000-0000-0000-00000000000a', c, n FROM (VALUES (1, 'Alice')) t(c, n)");
        }

        List<Recipe> recipes = new RecipeRepository().loadRecipesForCharacter(con, A, "Alice", "Chef");

        assertEquals(1, recipes.size());
        assertEquals(20, recipes.get(0).recipeId);
    }

    @Test
    void loadRecipesForCharacter_knownViaThisCharactersOwnRecipes_isIncluded() throws Exception {
        try (Statement st = con.createStatement()) {
            st.execute("""
                INSERT INTO recipes (recipe_id, output_item_id, output_item_count, min_rating, disciplines)
                VALUES (21, 2100, 1, 0, ARRAY['Chef'])
                """);
            st.execute("INSERT INTO characters (account_id, character_id, name) SELECT '10000000-0000-0000-0000-00000000000a', c, n FROM (VALUES (1, 'Alice')) t(c, n)");
            st.execute("INSERT INTO character_recipes (account_id, character_id, recipe_id) SELECT '10000000-0000-0000-0000-00000000000a', c, r FROM (VALUES (1, 21)) t(c, r)");
        }

        List<Recipe> recipes = new RecipeRepository().loadRecipesForCharacter(con, A, "Alice", "Chef");

        assertEquals(1, recipes.size());
        assertEquals(21, recipes.get(0).recipeId);
    }

    @Test
    void loadRecipesForCharacter_knownOnlyByAnotherCharacter_isIncluded() throws Exception {
        // DQ-010 / STORY-DOM-019: recipe ownership is account-wide, so a recipe unlocked only by
        // another character on the account is already known for the selected character too - this
        // character-scoped entry point must agree with loadRecipes(discipline)'s account-wide
        // knowledge decision (RecipeKnowledgePolicy.isKnownAccountWide), not just this character's
        // own character_recipes rows. This intentionally changes STORY-DOM-018's characterization,
        // where this entry point still excluded another character's unlock.
        try (Statement st = con.createStatement()) {
            st.execute("""
                INSERT INTO recipes (recipe_id, output_item_id, output_item_count, min_rating, disciplines)
                VALUES (22, 2200, 1, 0, ARRAY['Chef'])
                """);
            st.execute("INSERT INTO characters (account_id, character_id, name) SELECT '10000000-0000-0000-0000-00000000000a', c, n FROM (VALUES (1, 'Alice'), (2, 'Bob')) t(c, n)");
            st.execute("INSERT INTO character_recipes (account_id, character_id, recipe_id) SELECT '10000000-0000-0000-0000-00000000000a', c, r FROM (VALUES (1, 22)) t(c, r)");
        }

        List<Recipe> recipes = new RecipeRepository().loadRecipesForCharacter(con, A, "Bob", "Chef");

        assertEquals(1, recipes.size());
        assertEquals(22, recipes.get(0).recipeId);
    }

    @Test
    void loadMissingDiscoverableRecipeIdsForCharacter_discoverableAndUnknown_isIncluded() throws Exception {
        try (Statement st = con.createStatement()) {
            st.execute("""
                INSERT INTO recipes (recipe_id, output_item_id, output_item_count, min_rating, disciplines, flags)
                VALUES (30, 3000, 1, 0, ARRAY['Chef'], NULL)
                """);
            st.execute("INSERT INTO characters (account_id, character_id, name) SELECT '10000000-0000-0000-0000-00000000000a', c, n FROM (VALUES (1, 'Alice')) t(c, n)");
        }

        List<Integer> missing = new RecipeRepository()
                .loadMissingDiscoverableRecipeIdsForCharacter(con, A, "Alice", "All");

        assertEquals(List.of(30), missing);
    }

    @Test
    void loadMissingDiscoverableRecipeIdsForCharacter_knownViaAccountRecipes_isExcluded() throws Exception {
        try (Statement st = con.createStatement()) {
            st.execute("""
                INSERT INTO recipes (recipe_id, output_item_id, output_item_count, min_rating, disciplines, flags)
                VALUES (31, 3100, 1, 0, ARRAY['Chef'], NULL)
                """);
            st.execute("INSERT INTO account_recipes (account_id, recipe_id) SELECT '10000000-0000-0000-0000-00000000000a', v FROM (VALUES (31)) t(v)");
            st.execute("INSERT INTO characters (account_id, character_id, name) SELECT '10000000-0000-0000-0000-00000000000a', c, n FROM (VALUES (1, 'Alice')) t(c, n)");
        }

        List<Integer> missing = new RecipeRepository()
                .loadMissingDiscoverableRecipeIdsForCharacter(con, A, "Alice", "All");

        assertTrue(missing.isEmpty());
    }

    @Test
    void loadMissingDiscoverableRecipeIdsForCharacter_knownViaThisCharactersOwnRecipes_isExcluded() throws Exception {
        try (Statement st = con.createStatement()) {
            st.execute("""
                INSERT INTO recipes (recipe_id, output_item_id, output_item_count, min_rating, disciplines, flags)
                VALUES (32, 3200, 1, 0, ARRAY['Chef'], NULL)
                """);
            st.execute("INSERT INTO characters (account_id, character_id, name) SELECT '10000000-0000-0000-0000-00000000000a', c, n FROM (VALUES (1, 'Alice')) t(c, n)");
            st.execute("INSERT INTO character_recipes (account_id, character_id, recipe_id) SELECT '10000000-0000-0000-0000-00000000000a', c, r FROM (VALUES (1, 32)) t(c, r)");
        }

        List<Integer> missing = new RecipeRepository()
                .loadMissingDiscoverableRecipeIdsForCharacter(con, A, "Alice", "All");

        assertTrue(missing.isEmpty());
    }

    @Test
    void loadMissingDiscoverableRecipeIdsForCharacter_knownOnlyByAnotherCharacter_isCandidateForTheOtherOnly() throws Exception {
        // DQ-010 revised (STORY-CRAFT-430): Discovery counts per character. Changed from the account-wide
        // assertion (empty for Bob): a recipe only Alice knows is still a candidate for Bob.
        try (Statement st = con.createStatement()) {
            st.execute("""
                INSERT INTO recipes (recipe_id, output_item_id, output_item_count, min_rating, disciplines, flags)
                VALUES (34, 3400, 1, 0, ARRAY['Chef'], NULL), (35, 3500, 1, 0, ARRAY['Chef'], NULL)
                """);
            st.execute("INSERT INTO characters (account_id, character_id, name) SELECT '10000000-0000-0000-0000-00000000000a', c, n FROM (VALUES (1, 'Alice'), (2, 'Bob')) t(c, n)");
            st.execute("INSERT INTO character_recipes (account_id, character_id, recipe_id) SELECT '10000000-0000-0000-0000-00000000000a', c, r FROM (VALUES (1, 34)) t(c, r)");
            st.execute("INSERT INTO account_recipes (account_id, recipe_id) SELECT '10000000-0000-0000-0000-00000000000a', v FROM (VALUES (35)) t(v)");
        }
        RecipeRepository repo = new RecipeRepository();

        assertEquals(List.of(34), repo.loadMissingDiscoverableRecipeIdsForCharacter(con, A, "Bob", "All"));
        // Alice knows 34; 35 is account-unlocked and never a candidate
        assertTrue(repo.loadMissingDiscoverableRecipeIdsForCharacter(con, A, "Alice", "All").isEmpty());
        // unknown / differently cased name matches no character's knowledge
        assertEquals(List.of(34), repo.loadMissingDiscoverableRecipeIdsForCharacter(con, A, "alice", "All"));
        // known set for Discovery ingredient resolution is per character, account-wide users unchanged
        assertTrue(repo.loadKnownRecipeIdsForCharacter(con, A, "Bob").contains(35));
        assertFalse(repo.loadKnownRecipeIdsForCharacter(con, A, "Bob").contains(34));
        assertTrue(repo.loadKnownRecipeIdsForCharacter(con, A, "Alice").contains(34));
        assertTrue(repo.loadKnownRecipeIds(con, A).contains(34));
    }

    @Test
    void loadMissingDiscoverableRecipeIdsForCharacter_nonDiscoverableFlaggedRecipe_isExcludedRegardlessOfKnowledge() throws Exception {
        try (Statement st = con.createStatement()) {
            st.execute("""
                INSERT INTO recipes (recipe_id, output_item_id, output_item_count, min_rating, disciplines, flags)
                VALUES (33, 3300, 1, 0, ARRAY['Chef'], ARRAY['AutoLearned'])
                """);
            st.execute("INSERT INTO characters (account_id, character_id, name) SELECT '10000000-0000-0000-0000-00000000000a', c, n FROM (VALUES (1, 'Alice')) t(c, n)");
        }

        List<Integer> missing = new RecipeRepository()
                .loadMissingDiscoverableRecipeIdsForCharacter(con, A, "Alice", "All");

        assertTrue(missing.isEmpty());
    }

    @Test
    void knowledgeCrossCheck_recipeKnownOnlyByAnotherCharacterAgreesAcrossAllThreeEntryPoints() throws Exception {
        // STORY-DOM-019 resolves the disagreement STORY-DOM-018 preserved and characterized
        // (docs/KNOWN_PROBLEMS.md section 4.2): loadRecipes, loadRecipesForCharacter and
        // loadMissingDiscoverableRecipeIdsForCharacter must now all agree that a recipe unlocked by
        // ANY character on the account is known account-wide (RecipeKnowledgePolicy.isKnownAccountWide,
        // DOMAIN_SPEC.md section 34/35, DQ-010) - it is not a Discovery candidate for a different,
        // selected character, and it is included in that character's recipe list.
        try (Statement st = con.createStatement()) {
            st.execute("""
                INSERT INTO recipes (recipe_id, output_item_id, output_item_count, min_rating, disciplines, flags)
                VALUES (40, 4000, 1, 0, ARRAY['Chef'], NULL)
                """);
            st.execute("INSERT INTO characters (account_id, character_id, name) SELECT '10000000-0000-0000-0000-00000000000a', c, n FROM (VALUES (1, 'Alice'), (2, 'Bob')) t(c, n)");
            st.execute("INSERT INTO character_recipes (account_id, character_id, recipe_id) SELECT '10000000-0000-0000-0000-00000000000a', c, r FROM (VALUES (1, 40)) t(c, r)");
        }

        List<Recipe> allRecipes = new RecipeRepository().loadRecipes(con, A, "All");
        List<Recipe> recipesForBob = new RecipeRepository().loadRecipesForCharacter(con, A, "Bob", "Chef");
        List<Integer> missingForBob = new RecipeRepository()
                .loadMissingDiscoverableRecipeIdsForCharacter(con, A, "Bob", "All");

        assertTrue(allRecipes.stream().anyMatch(r -> r.recipeId == 40),
                "loadRecipes should treat a recipe known by any character as known account-wide");
        assertTrue(recipesForBob.stream().anyMatch(r -> r.recipeId == 40),
                "loadRecipesForCharacter should treat a recipe known by any character as known "
                        + "account-wide for a different selected character too");
        // Changed (STORY-CRAFT-430): Discovery candidates are per character, so the recipe stays a candidate for Bob.
        assertEquals(List.of(40), missingForBob,
                "Discovery counts per character: a recipe known only by Alice is still a candidate for Bob");
    }

    @Test
    void currencyRequirementRecipeIsNotCostedAsItemOnlyButKeepsExactQuantities() throws Exception {
        try (Statement st = con.createStatement()) {
            st.execute("""
                INSERT INTO recipes (recipe_id, output_item_id, output_item_count, min_rating, disciplines)
                VALUES (10, 1000, 1, 0, ARRAY['Chef']), (11, 1100, 1, 0, ARRAY['Chef'])
                """);
            st.execute("INSERT INTO recipe_ingredients (recipe_id, item_id, count) VALUES (10, 5, 4), (11, 5, 1)");
            // legacy cached guild recipe: ingredients cleared, only the raw guild requirement remains
            st.execute("""
                INSERT INTO recipes (recipe_id, output_item_id, output_item_count, min_rating, disciplines, guild_ingredients)
                VALUES (12, 1200, 1, 0, ARRAY['Chef'], '[{"upgrade_id": 721, "count": 8}]'::jsonb)
                """);
            // currency id 61 deliberately equals an existing item id range: namespaces must not mix
            st.execute("""
                INSERT INTO recipe_non_item_requirements (recipe_id, kind, ref_id, count)
                VALUES (10, 'Currency', 61, 30), (10, 'Currency', 50, 2), (10, 'Mystery', 9, 1)
                """);
            st.execute("INSERT INTO account_recipes (account_id, recipe_id) SELECT '10000000-0000-0000-0000-00000000000a', v FROM (VALUES (10),(11),(12)) t(v)");
        }
        RecipeRepository repo = new RecipeRepository();

        // Recipe 10 carries a requirement of an unsupported kind: quarantined everywhere, never free/item-only.
        assertEquals(List.of(11), repo.loadRecipes(con, A, "All").stream().map(r -> r.recipeId).toList());
        assertEquals(List.of(11), repo.loadAllRecipes(con).stream().map(r -> r.recipeId).toList());
        assertEquals(List.of(11), repo.loadRecipesForCharacter(con, A, "x", "Chef").stream().map(r -> r.recipeId).toList());
        assertEquals(java.util.Set.of(10, 12), repo.loadUnsupportedRecipeIds(con));
        assertEquals(List.of(new craft.CurrencyRequirement(50, 2), new craft.CurrencyRequirement(61, 30)),
                repo.loadCurrencyRequirements(con).get(10));
        assertEquals(null, repo.loadCurrencyRequirements(con).get(11));
    }
}
