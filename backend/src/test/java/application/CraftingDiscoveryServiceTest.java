package application;

import craft.CraftResult;
import craft.CraftingGraph;
import craft.CraftingPlanner;
import craft.CraftingSettings;
import craft.Ingredient;
import craft.PriceQuote;
import craft.Recipe;
import org.junit.jupiter.api.Test;
import repo.CraftingGraphCache;
import repo.DiscChoice;
import repo.InventoryRepository;
import repo.ItemRepository;
import repo.tp.TpPriceRepository;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Application-layer orchestration tests (ARCHITECTURE.md section 2, STORY-APP-002) for
 * {@link CraftingDiscoveryService}: fake/in-memory adapters replace every repository and the
 * crafting-graph cache, so these run without PostgreSQL, while the real {@link CraftingPlanner}
 * (wrapped to record its inputs) still performs the actual domain calculation - this suite proves
 * orchestration/wiring, not domain math (that is covered by {@code craft.*} tests).
 */
class CraftingDiscoveryServiceTest {

    private static final Recipe RECIPE = new Recipe(
            1, 100, 1, 0, "Chef", List.of(new Ingredient(200, 2)));
    private static final Recipe OTHER_RECIPE = new Recipe(
            2, 999, 1, 0, "Chef", List.of());

    private static final model.AccountScope SCOPE =
            model.AccountScope.of(java.util.UUID.fromString("00000000-0000-0000-0000-0000000000a1"));

    @Test
    void freshnessClockSetBeforeOrAfterBindingIsTheClockTheScopedReadsAreBoundWith() {
        java.time.Clock before = java.time.Clock.fixed(java.time.Instant.parse("2026-01-01T00:00:00Z"), java.time.ZoneOffset.UTC);
        java.time.Clock after = java.time.Clock.fixed(java.time.Instant.parse("2026-06-01T00:00:00Z"), java.time.ZoneOffset.UTC);
        java.util.List<java.time.Clock> bound = new ArrayList<>();
        var unbound = new CraftingDiscoveryService(new FakeTpPriceRepository(), new FakeItemRepository(),
                new FakeCraftingGraphCache(List.of(RECIPE)), new RecordingCraftingPlanner(),
                (scope, clock) -> {
                    bound.add(clock);
                    return null;
                });

        unbound.withFreshness(before, java.time.Duration.ofHours(1)).forScope(SCOPE);
        assertSame(before, bound.get(bound.size() - 1), "clock set before binding is used");

        var service = unbound.forScope(SCOPE);
        service.withFreshness(after, java.time.Duration.ofHours(1));
        assertSame(after, bound.get(bound.size() - 1),
                "withFreshness after forScope must rebind the scoped reads with the new clock");
    }

    private static CraftingSettings settings(boolean useOwnMats, boolean allowBuying) {
        return new CraftingSettings(useOwnMats, allowBuying, 0, false, false, false);
    }

    private static CraftingDiscoveryService serviceWith(FakeRecipeRepository recipeRepo,
                                                         FakeInventoryRepository invRepo,
                                                         FakeTpPriceRepository tpRepo,
                                                         FakeItemRepository itemRepo,
                                                         List<Recipe> graphRecipes,
                                                         RecordingCraftingPlanner planner) {
        return serviceWith(recipeRepo, invRepo, tpRepo, itemRepo, new FakeCraftingGraphCache(graphRecipes), planner);
    }

    /** The unbound service is bound to {@link #SCOPE}; the in-memory reads fail if given any other account. */
    private static CraftingDiscoveryService serviceWith(FakeRecipeRepository recipeRepo,
                                                         FakeInventoryRepository invRepo,
                                                         FakeTpPriceRepository tpRepo,
                                                         FakeItemRepository itemRepo,
                                                         CraftingGraphCache graphCache,
                                                         CraftingPlanner planner) {
        return new CraftingDiscoveryService(tpRepo, itemRepo, graphCache, planner,
                (scope, clock) -> new CraftingDiscoveryService.ScopedInputs() {
                    @Override
                    public CraftingDiscoveryService.MissingRecipes missingRecipes(String charName, String discipline)
                            throws SQLException {
                        assertEquals(SCOPE, scope);
                        return recipeRepo.missing(charName, discipline);
                    }

                    @Override
                    public Map<Integer, InventoryRepository.OwnedQuantity> ownedInventory(String charName) {
                        assertEquals(SCOPE, scope);
                        return invRepo.owned(charName);
                    }
                }).forScope(SCOPE);
    }

    @Test
    void rejectsScopesWithoutOneSelectedCharacterAndDiscipline() {
        var service = serviceWith(new FakeRecipeRepository(), new FakeInventoryRepository(),
                new FakeTpPriceRepository(), new FakeItemRepository(), List.of(RECIPE),
                new RecordingCraftingPlanner());

        assertThrows(IllegalArgumentException.class,
                () -> service.reload(DiscChoice.all(), settings(true, true)));
        assertThrows(IllegalArgumentException.class,
                () -> service.reload(DiscChoice.disciplineOnly("Chef"), settings(true, true)));
    }

    @Test
    void theUnboundBuilderRefusesAnyReadUntilBoundToAnAccount() {
        var unbound = new CraftingDiscoveryService(new FakeTpPriceRepository(), new FakeItemRepository(),
                new FakeCraftingGraphCache(List.of(RECIPE)), new RecordingCraftingPlanner(),
                (scope, clock) -> { throw new AssertionError("must not bind without forScope"); });

        assertThrows(IllegalStateException.class,
                () -> unbound.reload(DiscChoice.charDiscipline("Chef", 400, "Aria"), settings(true, true)));
        assertThrows(IllegalStateException.class, unbound::inputState);
    }

    @Test
    void missingRecipesAreFilteredToTheGraphAndTheCharacterLevelCeiling() throws SQLException {
        var recipeRepo = new FakeRecipeRepository();
        recipeRepo.missingIds = List.of(1, 2);
        var planner = new RecordingCraftingPlanner();
        // Recipe 2 requires a higher rating than the chosen entry's maxLevel allows.
        Recipe tooHigh = new Recipe(2, 999, 1, 500, "Chef", List.of());
        var service = serviceWith(recipeRepo, new FakeInventoryRepository(), new FakeTpPriceRepository(),
                new FakeItemRepository(), List.of(RECIPE, tooHigh), planner);

        CraftingDiscoveryService.DiscoveryData data =
                service.reload(DiscChoice.charDiscipline("Chef", 100, "Aria"), settings(false, false));

        assertEquals("Aria", recipeRepo.capturedCharName);
        assertEquals("Chef", recipeRepo.capturedDiscipline);
        assertEquals(List.of(RECIPE), data.visibleRecipes(), "Recipe 2 exceeds the char entry's maxLevel and must be excluded");
        assertEquals(1, planner.capturedAllowedRecipeIds.size());
        assertTrue(planner.capturedAllowedRecipeIds.contains(1));
    }

    @Test
    void noMissingRecipesShortCircuitsBeforeLoadingInventoryPriceOrItemData() throws SQLException {
        var recipeRepo = new FakeRecipeRepository();
        recipeRepo.missingIds = List.of();
        var invRepo = new FakeInventoryRepository();
        var tpRepo = new FakeTpPriceRepository();
        var itemRepo = new FakeItemRepository();
        var planner = new RecordingCraftingPlanner();
        var service = serviceWith(recipeRepo, invRepo, tpRepo, itemRepo, List.of(RECIPE), planner);

        CraftingDiscoveryService.DiscoveryData data =
                service.reload(DiscChoice.charDiscipline("Chef", 400, "Aria"), settings(true, true));

        assertTrue(data.visibleRecipes().isEmpty());
        assertFalse(invRepo.calledForCharacter, "no missing recipes must skip the inventory load entirely");
        assertFalse(tpRepo.called, "no missing recipes must skip the TP price load entirely");
        assertFalse(itemRepo.called, "no missing recipes must skip the item load entirely");
        assertNull(planner.capturedAllowedRecipeIds, "no missing recipes must skip planner invocation entirely");
    }

    @Test
    void everyMissingRecipeAboveTheRatingYieldsAnEmptyResultForTheEmptyState() throws SQLException {
        var recipeRepo = new FakeRecipeRepository();
        recipeRepo.missingIds = List.of(2);
        var planner = new RecordingCraftingPlanner();
        Recipe tooHigh = new Recipe(2, 999, 1, 500, "Chef", List.of());
        var service = serviceWith(recipeRepo, new FakeInventoryRepository(), new FakeTpPriceRepository(),
                new FakeItemRepository(), List.of(tooHigh), planner);

        CraftingDiscoveryService.DiscoveryData data =
                service.reload(DiscChoice.charDiscipline("Chef", 45, "Aria"), settings(true, true));

        assertTrue(data.visibleRecipes().isEmpty(), "nothing up to the rating: an empty, successful result");
    }

    @Test
    void selectedCharacterBindingSplitIsHandedToPlanner() throws SQLException {
        var recipeRepo = new FakeRecipeRepository();
        recipeRepo.missingIds = List.of(1);
        var invRepo = new FakeInventoryRepository();
        invRepo.perCharacter = Map.of(200, new InventoryRepository.OwnedQuantity(3, 5));
        var planner = new RecordingCraftingPlanner();
        var service = serviceWith(recipeRepo, invRepo, new FakeTpPriceRepository(),
                new FakeItemRepository(), List.of(RECIPE), planner);

        service.reload(DiscChoice.charDiscipline("Chef", 400, "Aria"), settings(true, true));

        assertTrue(invRepo.calledForCharacter);
        assertEquals("Aria", invRepo.capturedCharacterName);
        assertEquals(Map.of(200, 3), planner.capturedSellable);
        assertEquals(Map.of(200, 5), planner.capturedBound);
    }

    @Test
    void selectedScopeCharacterAlwaysScopesOwnedInventory() throws SQLException {
        var recipeRepo = new FakeRecipeRepository();
        recipeRepo.missingIds = List.of(1);
        var invRepo = new FakeInventoryRepository();
        invRepo.perCharacter = Map.of(200, new InventoryRepository.OwnedQuantity(9, 0));
        var planner = new RecordingCraftingPlanner();
        var service = serviceWith(recipeRepo, invRepo, new FakeTpPriceRepository(),
                new FakeItemRepository(), List.of(RECIPE), planner);

        service.reload(DiscChoice.charDiscipline("Chef", 400, "Aria"), settings(true, true));

        assertTrue(invRepo.calledForCharacter);
        assertEquals("Aria", invRepo.capturedCharacterName);
        assertEquals(Map.of(200, 9), planner.capturedSellable);
        assertTrue(planner.capturedBound.isEmpty());
    }

    @Test
    void marketRowsNeverSeeTheInventoryAndTheOwnedPassOnlyDecidesTheFilter() throws SQLException {
        var recipeRepo = new FakeRecipeRepository();
        recipeRepo.missingIds = List.of(1);
        var invRepo = new FakeInventoryRepository();
        invRepo.perCharacter = Map.of(200, new InventoryRepository.OwnedQuantity(9, 0));
        var planner = new RecordingCraftingPlanner();
        var service = serviceWith(recipeRepo, invRepo, new FakeTpPriceRepository(),
                new FakeItemRepository(), List.of(RECIPE), planner);

        service.reload(DiscChoice.charDiscipline("Chef", 400, "Aria"), settings(false, false));

        assertEquals(2, planner.calls.size());
        assertEquals(Map.of(), planner.wallets.get(planner.wallets.size() - 1),
                "market profit must value currencies independently of the wallet");
        var market = planner.calls.get(0);
        assertTrue(market.sellable().isEmpty() && market.bound().isEmpty(),
                "market profit must not depend on the inventory");
        assertFalse(market.settings().useOwnMats);
        assertTrue(market.settings().allowBuying);
        assertTrue(market.settings().marketValuation);
        var owned = planner.calls.get(1);
        assertEquals(Map.of(200, 9), owned.sellable());
        assertTrue(owned.settings().useOwnMats);
        assertFalse(owned.settings().allowBuying);
    }

    @Test
    void blockedResultForUnpricedRequiredPurchaseIsReturnedNotDropped() throws SQLException {
        var recipeRepo = new FakeRecipeRepository();
        recipeRepo.missingIds = List.of(1);
        var tpRepo = new FakeTpPriceRepository();
        tpRepo.canned = Map.of(100, new PriceQuote(100, 110)); // no quote for ingredient item 200
        var planner = new RecordingCraftingPlanner();
        var service = serviceWith(recipeRepo, new FakeInventoryRepository(), tpRepo,
                new FakeItemRepository(), List.of(RECIPE), planner);

        CraftingDiscoveryService.DiscoveryData data =
                service.reload(DiscChoice.charDiscipline("Chef", 400, "Aria"), settings(true, true));

        CraftResult result = data.resultsByRecipeId().get(1);
        assertNotNull(result);
        assertEquals(craft.BlockedReason.PRICE_UNAVAILABLE, result.blockedReason);
    }

    @Test
    void discoveryEvaluatesOneAttemptWithoutTheProfitBudgetAndIncludesRecipeOutputQuantity() throws SQLException {
        var recipeRepo = new FakeRecipeRepository();
        recipeRepo.missingIds = List.of(1);
        Recipe batchRecipe = new Recipe(1, 100, 3, 0, "Chef", List.of(new Ingredient(200, 2)));
        var tpRepo = new FakeTpPriceRepository();
        tpRepo.canned = Map.of(100, new PriceQuote(20, 25), 200, new PriceQuote(2, 3));
        var service = serviceWith(recipeRepo, new FakeInventoryRepository(), tpRepo,
                new FakeItemRepository(), List.of(batchRecipe), new RecordingCraftingPlanner());

        CraftResult result = service.reload(DiscChoice.charDiscipline("Chef", 400, "Aria"),
                        new CraftingSettings(false, true, 1, false, false, true))
                .resultsByRecipeId().get(1);

        assertNotNull(result);
        assertEquals(1, result.craftableCount, "Discovery considers one attempt even with abundant purchasable inputs");
        assertEquals(3, batchRecipe.outputCount);
        assertEquals(60, result.revenueCopper, "the one craft sells all three output items");
        assertEquals(60, result.totalSellValueCopper);
        assertEquals(6, result.buyCostCopper, "one attempt consumes two units at 3 copper each");
        assertEquals(45, result.totalProfitCopper, "one-craft profit includes the fee on all output units");
    }

    @Test
    void discoveryUsesKnownAndDiscoverableIntermediateRecipesButExcludesUnknownNonDiscoverableRecipes() throws SQLException {
        Recipe target = new Recipe(10, 100, 1, 0, "Chef", List.of(new Ingredient(200, 1)));
        Recipe knownIntermediate = new Recipe(11, 200, 1, 0, "Chef", List.of(new Ingredient(300, 1)));
        Recipe discoverableIntermediate = new Recipe(12, 300, 2, 0, "Chef", List.of(new Ingredient(400, 1)));
        Recipe unavailableRecipe = new Recipe(13, 200, 1, 0, "Chef", List.of(new Ingredient(500, 1)));
        var recipeRepo = new FakeRecipeRepository();
        recipeRepo.missingIds = List.of(10, 12);
        recipeRepo.knownIds = Set.of(11);
        var tp = new FakeTpPriceRepository();
        tp.canned = Map.of(400, new PriceQuote(5, 7));
        var planner = new RecordingCraftingPlanner();
        var service = serviceWith(recipeRepo, new FakeInventoryRepository(), tp,
                new FakeItemRepository(), List.of(target, knownIntermediate, discoverableIntermediate,
                        unavailableRecipe), planner);

        var data = service.reload(DiscChoice.charDiscipline("Chef", 400, "Aria"), settings(false, true));

        assertEquals(List.of(10, 12), data.visibleRecipes().stream().map(r -> r.recipeId).toList());
        assertEquals(Set.of(10, 11, 12), planner.capturedAllowedRecipeIds,
                "known recipes and missing discoverable recipes can resolve, but database presence alone cannot");
        CraftResult result = data.resultsByRecipeId().get(10);
        assertNotNull(result);
        assertEquals(1, result.craftableCount, "the resolver follows both intermediate levels and buys the leaf");
        assertEquals(Map.of(400, 1), result.missingToBuyOne);
        assertEquals(7, result.buyCostCopper, "the selected ask quote is authoritative for this one attempt");
    }

    @Test
    void discoveryDetailCarriesOnlyExplicitKnownAndEligibleRecipeKnowledge() throws SQLException {
        Recipe target = new Recipe(1, 100, 1, 0, "Chef", List.of(new Ingredient(200, 1)));
        Recipe knownIntermediate = new Recipe(2, 200, 1, 0, "Chef", List.of());
        Recipe knownButIneligible = new Recipe(3, 200, 1, 500, "Tailor", List.of());
        var recipeRepo = new FakeRecipeRepository();
        recipeRepo.missingIds = List.of(1);
        recipeRepo.knownIds = Set.of(2, 3);
        var service = serviceWith(recipeRepo, new FakeInventoryRepository(), new FakeTpPriceRepository(),
                new FakeItemRepository(), List.of(target, knownIntermediate, knownButIneligible),
                new RecordingCraftingPlanner());

        var detail = service.resolveDetail(1, DiscChoice.charDiscipline("Chef", 400, "Aria"), settings(false, false));

        assertEquals(Set.of(2), detail.knownUsableRecipeIds());
        assertEquals(Set.of(1), detail.discoverableRecipeIds());
    }

    @Test
    void getResultByRecipeIdBuildsTreeOnceAndReloadDropsStaleEntries() throws SQLException {
        var recipeRepo = new FakeRecipeRepository();
        recipeRepo.missingIds = List.of(1);
        var tpRepo = new FakeTpPriceRepository();
        tpRepo.canned = Map.of(100, new PriceQuote(100, 110), 200, new PriceQuote(10, 10));
        var planner = new RecordingCraftingPlanner();
        var graphCache = new FakeCraftingGraphCache(List.of(RECIPE));
        var service = serviceWith(recipeRepo, new FakeInventoryRepository(), tpRepo,
                new FakeItemRepository(), graphCache, planner);

        service.reload(DiscChoice.charDiscipline("Chef", 400, "Aria"), settings(true, true));

        CraftResult first = service.getResultByRecipeId(1);
        assertNotNull(first);
        assertNotNull(first.tree);

        CraftResult second = service.getResultByRecipeId(1);
        assertSame(first.tree, second.tree, "tree must be built once and cached, not rebuilt per call");

        // A later reload() whose crafting graph no longer contains recipe 1 must not leak the
        // previous reload's cached result (mirrors STORY-APP-001 acceptance criterion 3).
        recipeRepo.missingIds = List.of(2);
        graphCache.recipes = List.of(OTHER_RECIPE);
        service.reload(DiscChoice.charDiscipline("Chef", 400, "Aria"), settings(true, true));

        assertNull(service.getResultByRecipeId(1));
    }

    @Test
    void itemNameAndSellUnitReflectTheMostRecentSuccessfulReload() throws SQLException {
        var recipeRepo = new FakeRecipeRepository();
        recipeRepo.missingIds = List.of(1);
        var tpRepo = new FakeTpPriceRepository();
        tpRepo.canned = Map.of(200, new PriceQuote(50, 60));
        var itemRepo = new FakeItemRepository();
        itemRepo.canned = Map.of(200, new ItemRepository.ItemInfo(200, "Ore", null));
        var planner = new RecordingCraftingPlanner();
        var service = serviceWith(recipeRepo, new FakeInventoryRepository(), tpRepo, itemRepo,
                List.of(RECIPE), planner);

        service.reload(DiscChoice.charDiscipline("Chef", 400, "Aria"), settings(true, true));

        assertEquals("Ore", service.itemName(200));
        assertEquals(60, service.itemSellUnit(200, true));
        assertEquals(50, service.itemSellUnit(200, false));

        // A subsequent reload with no missing recipes must not clear the previous lookup data.
        recipeRepo.missingIds = List.of();
        service.reload(DiscChoice.charDiscipline("Chef", 400, "Aria"), settings(true, true));

        assertEquals("Ore", service.itemName(200), "stale lookup data must survive a short-circuited reload");
        assertEquals(60, service.itemSellUnit(200, true));
    }

    @Test
    void repositoryFailurePropagatesFromReload() {
        var recipeRepo = new FakeRecipeRepository();
        recipeRepo.failure = new SQLException("simulated repository failure");
        var planner = new RecordingCraftingPlanner();
        var service = serviceWith(recipeRepo, new FakeInventoryRepository(), new FakeTpPriceRepository(),
                new FakeItemRepository(), List.of(RECIPE), planner);

        assertThrows(SQLException.class, () ->
                service.reload(DiscChoice.charDiscipline("Chef", 400, "Aria"), settings(false, false)));
    }

    // ---------- Fake/in-memory adapters (ARCHITECTURE.md section 2) ----------

    /** {@code recipes} is mutable so a test can change what the "cache file" contains between two reload() calls. */
    private static class FakeCraftingGraphCache extends CraftingGraphCache {
        List<Recipe> recipes;

        FakeCraftingGraphCache(List<Recipe> recipes) {
            super(null);
            this.recipes = recipes;
        }

        @Override
        public CraftingGraph load() {
            return new CraftingGraph(recipes);
        }
    }

    private static class FakeRecipeRepository {
        List<Integer> missingIds = List.of();
        Set<Integer> knownIds = Set.of();
        SQLException failure;
        String capturedCharName;
        String capturedDiscipline;

        CraftingDiscoveryService.MissingRecipes missing(String charName, String discipline) throws SQLException {
            if (failure != null) throw failure;
            capturedCharName = charName;
            capturedDiscipline = discipline;
            return new CraftingDiscoveryService.MissingRecipes(missingIds, missingIds.isEmpty() ? Set.of() : knownIds);
        }
    }

    private static class FakeInventoryRepository {
        Map<Integer, InventoryRepository.OwnedQuantity> perCharacter = Map.of();
        boolean calledForCharacter = false;
        String capturedCharacterName;

        Map<Integer, InventoryRepository.OwnedQuantity> owned(String selectedCharacterName) {
            calledForCharacter = true;
            capturedCharacterName = selectedCharacterName;
            return perCharacter;
        }
    }

    private static class FakeTpPriceRepository extends TpPriceRepository {
        Map<Integer, PriceQuote> canned = Map.of();
        boolean called = false;

        @Override
        public Map<Integer, PriceQuote> loadTpQuotes(Set<Integer> itemIds) {
            called = true;
            return canned;
        }
    }

    private static class FakeItemRepository extends ItemRepository {
        Map<Integer, ItemInfo> canned = Map.of();
        boolean called = false;

        @Override
        public Map<Integer, ItemInfo> loadItems(Set<Integer> itemIds) {
            called = true;
            return canned;
        }
    }

    private static class RecordingCraftingPlanner extends CraftingPlanner {
        List<Recipe> capturedRecipes;
        Map<Integer, Integer> capturedSellable;
        Map<Integer, Integer> capturedBound;
        Map<Integer, PriceQuote> capturedTp;
        CraftingSettings capturedSettings;
        Set<Integer> capturedAllowedRecipeIds;
        record Call(Map<Integer, Integer> sellable, Map<Integer, Integer> bound, CraftingSettings settings) { }
        final List<Call> calls = new java.util.ArrayList<>();
        final List<Map<Integer, Integer>> wallets = new java.util.ArrayList<>();

        /** Keeps this recording instance in the chain and notes the wallet each evaluation is configured with. */
        @Override
        public CraftingPlanner withWallet(Map<Integer, Integer> wallet) {
            wallets.add(wallet);
            return this;
        }

        @Override
        public Map<Integer, CraftResult> evaluateAllSingleCraft(List<Recipe> recipes,
                                                      Map<Integer, Integer> sellableInventory,
                                                      Map<Integer, Integer> boundInventory,
                                                      Map<Integer, PriceQuote> tp,
                                                      CraftingSettings settings,
                                                      Set<Integer> allowedRecipeIds) {
            calls.add(new Call(sellableInventory, boundInventory, settings));
            this.capturedRecipes = recipes;
            this.capturedSellable = sellableInventory;
            this.capturedBound = boundInventory;
            this.capturedTp = tp;
            this.capturedSettings = settings;
            this.capturedAllowedRecipeIds = allowedRecipeIds;
            return super.evaluateAllSingleCraft(recipes, sellableInventory, boundInventory, tp, settings, allowedRecipeIds);
        }
    }
}
