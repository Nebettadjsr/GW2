package web;

import application.CraftingProfitService;
import craft.Ingredient;
import craft.MysticForgeCatalog;
import craft.PriceQuote;
import craft.Recipe;
import craft.RecipeSource;
import org.junit.jupiter.api.Test;
import repo.ItemRepository;
import repo.tp.TpPriceRepository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class MysticForgeApiControllerTest {

    /** The catalogue reads item data from its own item table and quotes in one batched call, never touching a planner or account. */
    @Test
    void catalogueIsCheapMetadataWithReliableSubtypeQuotesAndSeparateReferenceRows() throws Exception {
        Recipe bow = new Recipe(-1, 500, 1, 0, "", List.of(new Ingredient(1, 2)), List.of(), RecipeSource.MYSTIC_FORGE);
        Recipe promo = Recipe.forgeWithExpectedYield(-2, 600, craft.ExpectedYield.of("18.92", 10, 40),
                List.of(new Ingredient(600, 1)));
        var catalog = new MysticForgeCatalog(List.of(bow, promo), 0, "test");
        AtomicInteger quoteCalls = new AtomicInteger();
        Map<Integer, ItemRepository.ItemInfo> items = new HashMap<>();
        items.put(500, new ItemRepository.ItemInfo(500, "Aurene's Wing", "https://i/x.png", 0, "Weapon", "LongBow"));
        items.put(600, new ItemRepository.ItemInfo(600, "Gossamer Scrap", null, 0, "CraftingMaterial", null));
        var tp = new TpPriceRepository() {
            @Override public Map<Integer, PriceQuote> loadCurrentTradeableQuotes(Set<Integer> ids) {
                quoteCalls.incrementAndGet();
                return Map.of(500, new PriceQuote(1000, 1500), 600, new PriceQuote(0, null));
            }
        };
        var controller = new MysticForgeApiController(null, null,
                () -> ForgeTestCatalogs.withItems(catalog, items), tp);

        var out = controller.recipes();

        assertEquals(1, quoteCalls.get());
        assertEquals(2, out.recipeCount());
        assertEquals(2, out.referenceCount());
        var wing = out.recipes().stream().filter(r -> r.recipeId() == -1).findFirst().orElseThrow();
        assertEquals("LongBow", wing.itemSubtype());
        assertEquals("WEAPONS", wing.category());
        assertEquals("FIXED", wing.outcome());
        assertEquals(1500, wing.sellUnitCopper());
        assertEquals("https://wiki.guildwars2.com/wiki/Aurene%27s_Wing", wing.wikiUrl());
        var scrap = out.recipes().stream().filter(r -> r.recipeId() == -2).findFirst().orElseThrow();
        assertEquals("EXPECTED", scrap.outcome());
        assertEquals("18.92", scrap.expectedMean());
        assertEquals("MATERIALS", scrap.category());
        assertNull(scrap.buyUnitCopper(), "a zero quote is unpriced, not free");
        assertNull(scrap.sellUnitCopper());
        var refs = out.recipes().stream().filter(r -> "REFERENCE_RANDOM".equals(r.outcome())).toList();
        assertEquals(2, refs.size());
        assertTrue(refs.stream().allMatch(r -> r.outputCount() == 0 && r.expectedMean() == null),
                "a random Clover row never claims a fixed or expected yield");
    }

    /** The catalogue names the ingredients of the Full material list (same tree, depth limit and de-duplication), public data only. */
    @Test
    void catalogueCarriesTheNamesOfTheFullMaterialListWithoutAccountOrPriceData() throws Exception {
        Recipe bow = new Recipe(-1, 500, 1, 0, "", List.of(new Ingredient(700, 1), new Ingredient(800, 2)),
                List.of(), RecipeSource.MYSTIC_FORGE);
        Recipe promo = Recipe.forgeWithExpectedYield(-2, 600, craft.ExpectedYield.of("18.92", 10, 40),
                List.of(new Ingredient(800, 1)));
        // 700 <- 900 <- 950 <- 960: the list shows 700, 900 and 950 but stops before 960.
        List<Recipe> ordinary = List.of(
                new Recipe(10, 700, 1, 0, "", List.of(new Ingredient(900, 1)), List.of(), RecipeSource.ORDINARY),
                new Recipe(11, 900, 1, 0, "", List.of(new Ingredient(950, 1)), List.of(), RecipeSource.ORDINARY),
                new Recipe(12, 950, 1, 0, "", List.of(new Ingredient(960, 1)), List.of(), RecipeSource.ORDINARY));
        Map<Integer, ItemRepository.ItemInfo> items = new HashMap<>();
        for (int id : new int[] {500, 700, 800, 900, 950, 960}) {
            String name = switch (id) {
                case 500 -> "Aurene's Wing"; case 700 -> "Gift of Battle"; case 800 -> "Mystic Coin";
                case 900 -> "Obsidian Shard"; case 950 -> "Jade Dust"; default -> "Hidden Core";
            };
            items.put(id, new ItemRepository.ItemInfo(id, name, null, 0, id == 500 ? "Weapon" : "CraftingMaterial",
                    id == 500 ? "LongBow" : null));
        }
        var tp = new TpPriceRepository() {
            @Override public Map<Integer, PriceQuote> loadCurrentTradeableQuotes(Set<Integer> ids) { return Map.of(); }
        };
        var controller = new MysticForgeApiController(null, null, () -> ForgeTestCatalogs.withItems(new MysticForgeCatalog(List.of(bow, promo), 0, "test"), items),
                tp, () -> ordinary);

        var out = controller.recipes();

        var wing = out.recipes().stream().filter(r -> r.recipeId() == -1).findFirst().orElseThrow();
        assertEquals(List.of("Gift of Battle", "Obsidian Shard", "Jade Dust", "Mystic Coin"), wing.ingredientNames());
        assertFalse(wing.ingredientNames().contains("Hidden Core"), "beyond the list's depth");
        assertEquals(List.of(700, 900, 950, 800), wing.ingredientIds(), "same order as ingredientNames, nested ingredient included");
        assertFalse(wing.ingredientIds().contains(960), "beyond the list's depth");
        var scrap = out.recipes().stream().filter(r -> r.recipeId() == -2).findFirst().orElseThrow();
        // STORY-CRAFT-453: an expected-yield row has no material list tree, so it carries its direct ingredients (the
        // search used to find nothing because the row was skipped); the Clover reference rows carry theirs too.
        assertEquals(List.of("Mystic Coin"), scrap.ingredientNames());
        assertEquals(List.of(800), scrap.ingredientIds());
        var clover = out.recipes().stream().filter(r -> "REFERENCE_RANDOM".equals(r.outcome())).toList();
        assertEquals(2, clover.size());
        assertTrue(clover.stream().allMatch(r -> r.ingredientIds().containsAll(List.of(19925, 19976, 19721))));
        assertTrue(clover.stream().anyMatch(r -> r.ingredientIds().contains(20796)));
    }

    /** The row link opens the catalogue page of the recipe (with its "(level 35)" or "(Ascended)"), not the item name's page. */
    @Test
    void rowWikiLinkUsesTheCatalogPageTitleAndReferencesKeepTheItemName() throws Exception {
        Recipe satchel = new Recipe(-1, 500, 1, 0, "", List.of(new Ingredient(1, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        Recipe capacitor = new Recipe(-2, 501, 1, 0, "", List.of(new Ingredient(1, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        Recipe plain = new Recipe(-3, 502, 1, 0, "", List.of(new Ingredient(1, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        var base = new MysticForgeCatalog(List.of(satchel, capacitor, plain), Map.of(
                -1, new MysticForgeCatalog.Provenance("Recipe: Satchel of Hearty Masquerade Armor (Rare) (level 35)#recipe1", 1),
                -2, new MysticForgeCatalog.Provenance("Prototype Fractal Capacitor (Ascended)#recipe1", 1),
                -3, new MysticForgeCatalog.Provenance("Aurene's Wing#recipe1", 1)),
                new MysticForgeCatalog.Coverage(3, 3, 3, 0, Map.of()), "src", "lic", "ok", Map.of());
        Map<Integer, ItemRepository.ItemInfo> items = Map.of(
                500, new ItemRepository.ItemInfo(500, "Recipe: Satchel of Hearty Masquerade Armor (Rare)", null, 0, "Consumable", null),
                501, new ItemRepository.ItemInfo(501, "Prototype Fractal Capacitor", null, 0, "Trinket", "Accessory"),
                502, new ItemRepository.ItemInfo(502, "Aurene's Wing", null, 0, "Weapon", "LongBow"),
                19675, new ItemRepository.ItemInfo(19675, "Mystic Clover", null, 0, "Trophy", null));
        var tp = new TpPriceRepository() {
            @Override public Map<Integer, PriceQuote> loadCurrentTradeableQuotes(Set<Integer> ids) { return Map.of(); }
        };
        var out = new MysticForgeApiController(null, null, () -> ForgeTestCatalogs.withItems(base, items), tp).recipes();

        Map<Integer, String> links = new HashMap<>();
        out.recipes().forEach(r -> links.put(r.recipeId(), r.wikiUrl()));
        assertEquals("https://wiki.guildwars2.com/wiki/Recipe%3A_Satchel_of_Hearty_Masquerade_Armor_%28Rare%29_%28level_35%29", links.get(-1));
        assertEquals("https://wiki.guildwars2.com/wiki/Prototype_Fractal_Capacitor_%28Ascended%29", links.get(-2));
        assertEquals("https://wiki.guildwars2.com/wiki/Aurene%27s_Wing", links.get(-3), "a plain recipe links as before");
        assertTrue(out.recipes().stream().filter(r -> "REFERENCE_RANDOM".equals(r.outcome()))
                .allMatch(r -> "https://wiki.guildwars2.com/wiki/Mystic_Clover".equals(r.wikiUrl())));
    }

    private static application.TradingPostRefreshCoordinator coordinator(List<Set<Integer>> demanded, List<String> tasksAdmitted) {
        var gateway = new sync.TradingPostPriceRefreshGateway() {
            @Override public void syncTpPricesForIds(Set<Integer> ids) { demanded.add(new java.util.TreeSet<>(ids)); }
            @Override public void syncTpPricesForProfit() { tasksAdmitted.add("global"); }
            @Override public void syncTpPricesForProfit(model.AccountScope s) { tasksAdmitted.add("scope"); }
        };
        var tasks = new application.BackgroundTasks() {
            @Override public String submit(String op, Work w) { tasksAdmitted.add(op); return "t" + tasksAdmitted.size(); }
            @Override public java.util.Optional<Status> find(String id) { return java.util.Optional.empty(); }
        };
        return new application.TradingPostRefreshCoordinator(new application.TradingPostPriceRefreshService(gateway), tasks);
    }

    /**
     * No Forge catalogue path calls the GW2 item API or admits a metadata task: the cold (empty) item table gives
     * null name/icon/rarity/type, the response is never "completing", and only stale quotes are demanded (prices stay live).
     */
    @Test
    void catalogueNeverCompletesItemMetadataAndKeepsUnknownFieldsNull() throws Exception {
        Recipe infusion = new Recipe(-1, 106941, 1, 0, "", List.of(new Ingredient(1, 2)), List.of(), RecipeSource.MYSTIC_FORGE);
        var catalog = new MysticForgeCatalog(List.of(infusion), Map.of(), new MysticForgeCatalog.Coverage(1, 1, 1, 0, Map.of()),
                "src", "lic", "ok", Map.of(106941, new MysticForgeCatalog.CatalogItem(null, null, null, null, null, null, "WIKI")));
        var demanded = new java.util.ArrayList<Set<Integer>>();
        var tasks = new java.util.ArrayList<String>();
        var controller = new MysticForgeApiController(null, null, () -> catalog, new TpPriceRepository() {
            @Override public Map<Integer, PriceQuote> loadCurrentTradeableQuotes(Set<Integer> ids) { return Map.of(); }
            @Override public Set<Integer> staleOrMissingTradeable(Set<Integer> ids) { return Set.of(); }
        }, coordinator(demanded, tasks));

        var out = controller.recipes();

        assertFalse(out.completing());
        var row = out.recipes().stream().filter(r -> r.recipeId() == -1).findFirst().orElseThrow();
        assertEquals(106941, row.outputItemId());
        assertNull(row.name());
        assertNull(row.iconUrl());
        assertNull(row.rarity());
        assertNull(row.itemType());
        assertEquals(List.of(), tasks, "no metadata or other task is admitted");
        assertEquals(List.of(), demanded);
    }

    /** Prices stay live: stale quotes are demanded on the shared run as item ids only; the response is completing (price refresh pending). */
    @Test
    void staleQuoteDemandsOnlyPricesAndIsReportedAsCompleting() throws Exception {
        Recipe bow = new Recipe(-1, 500, 1, 0, "", List.of(new Ingredient(1, 2)), List.of(), RecipeSource.MYSTIC_FORGE);
        var demanded = new java.util.ArrayList<Set<Integer>>();
        var tasks = new java.util.ArrayList<String>();
        var controller = new MysticForgeApiController(null, null, () -> new MysticForgeCatalog(List.of(bow), 0, "t"),
                new TpPriceRepository() {
                    @Override public Map<Integer, PriceQuote> loadCurrentTradeableQuotes(Set<Integer> ids) { return Map.of(); }
                    @Override public Set<Integer> staleOrMissingTradeable(Set<Integer> ids) { return Set.of(500); }
                }, coordinator(demanded, tasks));

        assertTrue(controller.recipes().completing());
        assertEquals(1, tasks.size(), "one coalesced price task");
        controller.recipes();
        assertEquals(1, tasks.size(), "single-flight: a second read admits nothing new");
        assertEquals(List.of(), demanded, "the request thread did no upstream work");
    }

    /** Fresh quotes: no refresh is admitted and the response is not completing. */
    @Test
    void freshQuotesAreNotCompleting() throws Exception {
        Recipe bow = new Recipe(-1, 500, 1, 0, "", List.of(new Ingredient(1, 2)), List.of(), RecipeSource.MYSTIC_FORGE);
        var tasks = new java.util.ArrayList<String>();
        var controller = new MysticForgeApiController(null, null, () -> new MysticForgeCatalog(List.of(bow), 0, "t"),
                new TpPriceRepository() {
                    @Override public Map<Integer, PriceQuote> loadCurrentTradeableQuotes(Set<Integer> ids) { return Map.of(); }
                    @Override public Set<Integer> staleOrMissingTradeable(Set<Integer> ids) { return Set.of(); }
                }, coordinator(new java.util.ArrayList<>(), tasks));
        assertFalse(controller.recipes().completing());
        assertEquals(List.of(), tasks);
    }

    /** A failed quote check never fails the catalogue: the rows are served and the client is told to reread. */
    @Test
    void failedQuoteCheckStillServesTheRows() throws Exception {
        Recipe bow = new Recipe(-1, 500, 1, 0, "", List.of(new Ingredient(1, 2)), List.of(), RecipeSource.MYSTIC_FORGE);
        var controller = new MysticForgeApiController(null, null, () -> new MysticForgeCatalog(List.of(bow), 0, "t"),
                new TpPriceRepository() {
                    @Override public Map<Integer, PriceQuote> loadCurrentTradeableQuotes(Set<Integer> ids) { return Map.of(); }
                    @Override public Set<Integer> staleOrMissingTradeable(Set<Integer> ids) {
                        throw new IllegalStateException("db down");
                    }
                }, coordinator(new java.util.ArrayList<>(), new java.util.ArrayList<>()));
        var out = controller.recipes();
        assertTrue(out.completing());
        assertFalse(out.recipes().isEmpty());
    }

    /** Owner decision: Forge always counts all owned stock (no protection/reservation flag); only the six menu settings are added. */
    @Test
    void projectRequestCarriesOnlyRecipeTargetAndTheSixMenuSettings() {
        var names = java.util.Arrays.stream(web.dto.MysticForgeDtos.ProjectRequest.class.getRecordComponents())
                .map(java.lang.reflect.RecordComponent::getName).toList();
        assertEquals(List.of("recipeId", "target", "priceMode", "useOwn", "valueOwn", "daily", "promotions", "reduce"), names);
    }

    /** Validation happens before any account work: the (null) service is never reached for an invalid request. */
    @Test
    void invalidProjectRequestsAreRejectedBeforeAnyAccountWork() {
        var controller = new MysticForgeApiController(null, null, () -> new MysticForgeCatalog(List.of(), 0, "t"),
                new TpPriceRepository());
        var http = new org.springframework.mock.web.MockHttpServletRequest();
        for (var bad : List.of(new web.dto.MysticForgeDtos.ProjectRequest(null, 1L),
                new web.dto.MysticForgeDtos.ProjectRequest(5, 1L),          // ordinary recipe id, not a Forge id
                new web.dto.MysticForgeDtos.ProjectRequest(-1, 0L),
                new web.dto.MysticForgeDtos.ProjectRequest(-1, 9_999_999_999L))) {
            assertThrows(ApiValidationException.class, () -> controller.project(bad, http), String.valueOf(bad));
        }
        assertThrows(ApiValidationException.class, () -> controller.project(null, http));
    }

    @Test
    void categoryLinePerBatchIsTheCatalogueCountWhileNeededCoversAllBatches() {
        Recipe materials = new Recipe(-8, 30000, 1, 0, "", List.of(new craft.Ingredient(3000, 2)), List.of(),
                craft.RecipeSource.MYSTIC_FORGE)
                .withCategories(List.of(new craft.CategoryRequirement("Ascended scepter", 1, "Ascended scepter")));
        var context = new craft.ForgeProjectPlanner.Context(List.of(), null, null, Map.of());
        Map<Integer, PriceQuote> tp = Map.of(3000, new PriceQuote(1, 5));
        var project = new craft.ForgeProjectPlanner(List.of(materials)).plan(materials, 10, true,
                craft.ForgeProjectPlanner.Inventory.shared(Map.of()), context, null, tp, craft.ForgeSettings.DEFAULT);

        var dto = MysticForgeApiController.toProject(
                new CraftingProfitService.ForgeProjectData(project, false, true, 10, new HashMap<>(), tp, true), null);

        var line = dto.categories().getFirst();
        assertEquals(1, line.perBatch());
        assertEquals(10, line.needed());
    }

    @Test
    void categoryLineCarriesNameCountWikiUrlAndNoPrice() {
        Recipe antonina = new Recipe(-7, 30000, 1, 0, "", List.of(new craft.Ingredient(3000, 2)), List.of(),
                craft.RecipeSource.MYSTIC_FORGE)
                .withCategories(List.of(new craft.CategoryRequirement("Ascended scepter", 2, "Ascended scepter")));
        var facts = Map.of(500, new craft.CategoryRules.ItemFacts(500, "Scepter name", "Weapon", "Scepter", "Ascended", 5));
        var context = new craft.ForgeProjectPlanner.Context(List.of(), null, null, facts);
        Map<Integer, PriceQuote> tp = Map.of(3000, new PriceQuote(1, 5));
        var project = new craft.ForgeProjectPlanner(List.of(antonina)).plan(antonina, 1, true,
                craft.ForgeProjectPlanner.Inventory.shared(Map.of(500, 1L)), context, null, tp,
                new craft.ForgeSettings(craft.ForgeSettings.DEFAULT.priceMode(), true, false, craft.ForgeSettings.DEFAULT.daily(),
                        craft.ForgeSettings.DEFAULT.promotions(), craft.ForgeSettings.DEFAULT.reduce()));
        Map<Integer, ItemRepository.ItemInfo> info = new HashMap<>();
        info.put(500, new ItemRepository.ItemInfo(500, "Antique Scepter", null, 5, "Weapon", "Scepter", "Ascended", null));

        var dto = MysticForgeApiController.toProject(
                new CraftingProfitService.ForgeProjectData(project, false, true, 1, info, tp, true), null);

        var line = dto.categories().getFirst();
        assertEquals("Ascended scepter", line.name());
        assertEquals(2, line.needed());
        assertEquals(2, line.perBatch());
        assertEquals("https://wiki.guildwars2.com/wiki/Ascended_scepter", line.wikiUrl());
        assertNull(line.priceCopper());
        assertEquals(1, line.owned());
        assertEquals(1, line.missing());
        assertEquals("Antique Scepter", line.consumed().getFirst().item().name());
        assertTrue(dto.goldCostPartial(), "a missing category remainder keeps the project conditional");
        assertTrue(dto.ownedItems().stream().anyMatch(o -> o.item().itemId() == 500));
        assertTrue(dto.shopping().stream().noneMatch(l -> l.item().itemId() == 500), "never bought");
    }

    /** Planner already stops on gold overflow; the mapping must not throw again but expose an unavailable line total. */
    @Test
    void overflowingShoppingLineIsATruthfulIncompleteProjectNotAnHttpError() {
        Recipe g = Recipe.forgeWithExpectedYield(-78, 19745, craft.ExpectedYield.of("18.92", 10, 40), List.of(
                new craft.Ingredient(19748, 250)));
        var planner = new craft.ForgeProjectPlanner(List.of(g));
        Map<Integer, PriceQuote> tp = Map.of(19748, new PriceQuote(1, 100_000_000));
        var project = planner.plan(g, 1_000_000_000L, true, craft.ForgeProjectPlanner.Inventory.shared(Map.of()),
                craft.ForgeProjectPlanner.Context.NONE, Map.of(), tp);
        var data = new CraftingProfitService.ForgeProjectData(project, false, true, 1_000_000_000L, new HashMap<>(), tp, true);

        var dto = MysticForgeApiController.toProject(data, null);

        assertFalse(dto.complete());
        assertNotNull(dto.incompleteReason());
        var line = dto.shopping().stream().filter(l -> l.item().itemId() == 19748).findFirst().orElseThrow();
        assertEquals(250_000_000_000L, line.toAcquire());
        assertEquals(100_000_000L, line.unitCopper());
        assertNull(line.knownCopper(), "an overflowing total is unavailable, never zero or saturated");
    }

    @Test
    void notesMappingCarriesBackendFactsAndBothVariantsForThePopup() {
        Recipe root = new Recipe(-7, 900, 1, 0, "", List.of(), List.of(new craft.CurrencyRequirement(61, 210)),
                craft.RecipeSource.MYSTIC_FORGE);
        Recipe a = new Recipe(15120, 104934, 1, 0, "Artificer", List.of(new craft.Ingredient(5003, 4)));
        Recipe b = new Recipe(15131, 104934, 1, 0, "Artificer", List.of(new craft.Ingredient(5002, 3)));
        var planner = new craft.ForgeProjectPlanner(List.of(root, a, b));
        Map<Integer, PriceQuote> tp = Map.of(5003, new PriceQuote(null, 10), 5002, new PriceQuote(null, 100));
        var project = planner.plan(root, 1, true, craft.ForgeProjectPlanner.Inventory.shared(Map.of()),
                craft.ForgeProjectPlanner.Context.NONE, Map.of(61, 60L), tp);
        var data = new CraftingProfitService.ForgeProjectData(project, false, true, 1, new HashMap<>(), tp, true);

        var n = MysticForgeApiController.toProject(data, null).notes();

        assertEquals(210, n.needed());
        assertEquals(60L, n.walletUsed());
        assertEquals(150L, n.shortfall());
        assertEquals(1, n.containersCrafted());
        assertEquals(16L, n.estimateCopper());
        assertEquals(15120, n.basisRecipeId());
        assertEquals(2, n.variants().size());
        assertTrue(n.variants().get(0).basis());
    }

    /** A vendor currency total above Integer.MAX_VALUE stays exact and positive through domain and JSON. */
    @Test
    void vendorCurrencyTotalAboveIntRangeStaysExactThroughMapper() throws Exception {
        Recipe t = Recipe.forgeWithExpectedYield(-78, 19745, craft.ExpectedYield.of("1", 1, 1),
                List.of(new craft.Ingredient(20796, 1_000_000_000)));
        var planner = new craft.ForgeProjectPlanner(List.of(t,
                Recipe.vendor(-1_000_000_001, 20796, 10, List.of(new craft.CurrencyRequirement(23, 50)), 0)));
        var project = planner.planOutput(t, 1, craft.ForgeProjectPlanner.Inventory.shared(Map.of()),
                craft.ForgeProjectPlanner.Context.NONE, Map.of(), Map.of());
        var vendor = project.vendorPurchases().getFirst();
        assertEquals(100_000_000L, vendor.purchases());
        assertEquals(5_000_000_000L, vendor.currencies().getFirst().needed());
        assertEquals(5_000_000_000L, project.currencies().getFirst().needed());
        var dto = MysticForgeApiController.toProject(
                new CraftingProfitService.ForgeProjectData(project, false, true, 1, new HashMap<>(), Map.of(), true), null);
        var line = dto.shopping().stream().filter(s -> "VENDOR".equals(s.source())).findFirst().orElseThrow();
        assertEquals(5_000_000_000L, line.currencyCosts().getFirst().count());
        assertEquals(5_000_000_000L, dto.currencies().getFirst().needed());
        String json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(line.currencyCosts().getFirst());
        assertTrue(json.contains("\"count\":5000000000"), json);
    }

    /** Every project item and the catalogue go through the same-origin icon route; currencies get names; economics are backend-made. */
    @Test
    void projectMappingUsesSameOriginIconsHumanCurrenciesAndBackendEconomics() {
        String render = "https://render.guildwars2.com/file/0123456789ABCDEF0123456789ABCDEF01234567/66582.png";
        Recipe g = Recipe.forgeWithExpectedYield(-77, 19745, craft.ExpectedYield.of("18.92", 10, 40), List.of(
                new craft.Ingredient(19745, 1), new craft.Ingredient(19748, 250), new craft.Ingredient(20796, 5)));
        var planner = new craft.ForgeProjectPlanner(List.of(g,
                Recipe.vendor(-1_000_000_001, 20796, 10, List.of(new craft.CurrencyRequirement(23, 1)), 0)));
        Map<Integer, PriceQuote> tp = Map.of(19745, new PriceQuote(90, 100), 19748, new PriceQuote(1, 2));
        var project = planner.plan(g, 2, true, craft.ForgeProjectPlanner.Inventory.shared(Map.of()),
                craft.ForgeProjectPlanner.Context.NONE, Map.of(), tp);
        Map<Integer, ItemRepository.ItemInfo> info = new HashMap<>();
        info.put(19745, new ItemRepository.ItemInfo(19745, "Gossamer Scrap", render, 0, "CraftingMaterial", null));
        info.put(19748, new ItemRepository.ItemInfo(19748, "Bolt of Gossamer", render, 0, "CraftingMaterial", null));
        var data = new CraftingProfitService.ForgeProjectData(project, false, true, 2, info, tp, true);

        var dto = MysticForgeApiController.toProject(data, null);

        assertTrue(dto.output().iconUrl().startsWith("/api/items/19745/icon/"), dto.output().iconUrl());
        assertFalse(dto.output().iconUrl().contains("render.guildwars2.com"));
        dto.tree().children().forEach(c -> {
            if (c.item().iconUrl() != null) assertTrue(c.item().iconUrl().startsWith("/api/items/"), c.item().iconUrl());
        });
        var shards = dto.currencies().getFirst();
        assertEquals("Spirit Shards", shards.name());
        assertEquals(1L, shards.needed());
        assertEquals(0L, shards.owned(), "a known empty wallet map means exactly zero");
        assertEquals(1, dto.seed().externalSeedUnits());
        assertEquals("36.84", dto.seed().netExpectedOutput());
        assertEquals(3315L, dto.economics().expectedGrossProceedsCopper(), "proceeds use the bid 90, not the ask 100");
        assertEquals(497L, dto.economics().feeCopper());
        assertTrue(dto.economics().conditional());
    }

    /** Selected value setting reconciles the displayed margin: No excludes the owned 100c input, Yes subtracts it once. */
    @Test
    void equipmentMarginReconcilesWithSelectedOwnValueSetting() {
        Recipe t = new Recipe(-2, 900, 1, 0, "", List.of(new Ingredient(5001, 1), new Ingredient(5002, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        Map<Integer, PriceQuote> tp = Map.of(5001, new PriceQuote(1, 100), 5002, new PriceQuote(1, 50), 900, new PriceQuote(1000, 2000));
        for (boolean value : new boolean[] {false, true}) {
            var settings = new craft.ForgeSettings(craft.ForgeSettings.PriceMode.INSTANT_BUY, true, value,
                    craft.ForgeSettings.DailyMode.CRAFT, true, craft.ForgeSettings.ReduceMode.YES);
            var project = new craft.ForgeProjectPlanner(List.of(t)).plan(t, 1, false,
                    new craft.ForgeProjectPlanner.Inventory(Map.of(5001, 1), Map.of(), Map.of()),
                    craft.ForgeProjectPlanner.Context.NONE, Map.of(), tp, settings);
            var dto = MysticForgeApiController.toProject(new CraftingProfitService.ForgeProjectData(
                    project, false, false, 1, new HashMap<>(), tp, true), null);
            assertEquals(850L, dto.economics().expectedNetProceedsCopper());
            assertEquals(800L, dto.economics().marginOnShoppingCopper(), "cash-only margin never subtracts the owned input");
            assertEquals(value ? 799L : 800L, dto.economics().marginCopper(), "owned stock valued once at the instant-sell bid 1 (not the ask 100) only when valued");
        }
    }

    /**
     * Owner-approved displayed margin of an expected-yield (Material) root follows the SELECTED consumed path. Oracle:
     * seed Plate 600 x1 + Ore 5001 x2 -> mean 3 (min 2), 1 batch: no reuse before a second batch, expected 3 units, bid 100 -> gross 300,
     * fee 45, net 255. Buy-all inputs: seed ask 120 + 2 Ore ask 10 = 140 (internal comparator, margin 115).
     */
    @Test
    void expectedYieldMarginUsesTheSelectedConsumedPathNotTheBuyAllComparator() {
        Recipe promo = Recipe.forgeWithExpectedYield(-90, 600, craft.ExpectedYield.of("3", 2, 4),
                List.of(new Ingredient(600, 1), new Ingredient(5001, 2)));
        Map<Integer, PriceQuote> tp = Map.of(600, new PriceQuote(100, 120), 5001, new PriceQuote(6, 10));
        record Case(boolean useOwn, boolean valueOwn, long cost, long margin) { }
        for (Case c : List.of(new Case(false, false, 140, 115), new Case(true, true, 100, 155), new Case(true, false, 10, 245))) {
            var settings = new craft.ForgeSettings(craft.ForgeSettings.PriceMode.INSTANT_BUY, c.useOwn(), c.valueOwn(),
                    craft.ForgeSettings.DailyMode.CRAFT, false, craft.ForgeSettings.ReduceMode.NO);
            var project = new craft.ForgeProjectPlanner(List.of(promo)).plan(promo, 1, true,
                    new craft.ForgeProjectPlanner.Inventory(Map.of(600, 1, 5001, 1), Map.of(), Map.of()),
                    craft.ForgeProjectPlanner.Context.NONE, Map.of(), tp, settings);
            var dto = MysticForgeApiController.toProject(new CraftingProfitService.ForgeProjectData(
                    project, false, true, 1, new HashMap<>(), tp, true), null);
            String label = "useOwn=" + c.useOwn() + " valueOwn=" + c.valueOwn();
            var e = dto.economics();
            assertEquals(255L, e.expectedNetProceedsCopper(), label);
            assertEquals(c.cost(), e.goldInputCopper(), label + ": displayed deduction is the selected-path cost");
            assertEquals(c.margin(), e.marginCopper(), label);
            assertEquals(e.expectedNetProceedsCopper() - e.goldInputCopper(), e.marginCopper(), label + ": figures reconcile");
        }
    }

    @Test
    void lateEconomicsOverflowPublishesNoGuaranteedOutput() {
        Recipe t = new Recipe(-1, 900, 1, 0, "", List.of(new Ingredient(5001, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        var project = new craft.ForgeProjectPlanner(List.of(t)).planOutput(t, 999_999_999L,
                craft.ForgeProjectPlanner.Inventory.shared(Map.of()), craft.ForgeProjectPlanner.Context.NONE, Map.of(),
                Map.of(5001, new PriceQuote(null, 10_000_001)));
        var data = new CraftingProfitService.ForgeProjectData(project, true, true, 999_999_999L, new HashMap<>(), Map.of(), true);
        var dto = MysticForgeApiController.toProject(data, null);
        assertFalse(dto.complete());
        assertNotNull(dto.incompleteReason());
        assertNull(dto.guaranteedOutput());
    }

    /** Ask-only overflow: the cost/proceeds side is fine, only unitBuy * target leaves the exact range. */
    @Test
    void comparisonBuyTotalOverflowStopsTheProjectWithoutAGuaranteedOutput() {
        Recipe t = new Recipe(-2, 900, 1, 0, "", List.of(new Ingredient(5001, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        Map<Integer, PriceQuote> tp = Map.of(5001, new PriceQuote(1, 1), 900, new PriceQuote(1, 10_000_001));
        var project = new craft.ForgeProjectPlanner(List.of(t)).planOutput(t, 1_000_000_000L,
                craft.ForgeProjectPlanner.Inventory.shared(Map.of()), craft.ForgeProjectPlanner.Context.NONE, Map.of(), tp);
        assertTrue(project.complete(), "the planner alone cannot see the controller-side comparison range");
        var dto = MysticForgeApiController.toProject(
                new CraftingProfitService.ForgeProjectData(project, false, false, 1_000_000_000L, new HashMap<>(), tp, true), null);
        assertFalse(dto.complete());
        assertEquals("quantity exceeds the supported range", dto.incompleteReason());
        assertNull(dto.guaranteedOutput());
        assertEquals(10_000_001L, dto.comparison().unitBuyCopper());
        assertNull(dto.comparison().outputBuyTotalCopper(), "no saturated or zero total");
        assertNull(dto.comparison().savingsCopper());
        assertTrue(dto.goldCostPartial());
        assertNull(dto.economics().marginCopper(), "a range stop leaves no authoritative full margin");
        assertNull(dto.economics().marginOnShoppingCopper());
    }

    /** Both reference-only Clover variants at several batch counts: inputs scale, the root claims no output or craft. */
    @Test
    void referenceOnlyCloverRootNeverClaimsGuaranteedOutputNeededOrToCraft() {
        for (var ref : craft.ForgeReferenceRecipes.all()) {
            for (long batches : new long[] {1, 3, 10}) {
                Recipe root = ref.asPlanningTarget();
                var planner = new craft.ForgeProjectPlanner(List.of());
                var project = planner.plan(root, batches, true, craft.ForgeProjectPlanner.Inventory.shared(Map.of()),
                        craft.ForgeProjectPlanner.Context.NONE, Map.of(), Map.of());
                var data = new CraftingProfitService.ForgeProjectData(project, true, true, batches, new HashMap<>(), Map.of(), true);

                var dto = MysticForgeApiController.toProject(data, null);
                String label = ref.recipeId() + " x" + batches;

                assertNull(dto.guaranteedOutput(), label);
                assertEquals("REFERENCE_RANDOM", dto.outcome(), label);
                assertEquals("OUTPUT_QUANTITY", dto.targetKind(), label);
                assertNull(dto.economics(), label);
                assertNull(dto.seed(), label);
                var rootNode = dto.tree();
                assertEquals(0L, rootNode.needed(), label);
                assertEquals(0L, rootNode.toCraft(), label);
                assertEquals(0L, rootNode.fromOwned(), label);
                assertEquals(0L, rootNode.toAcquire(), label);
                assertEquals(ref.ingredients().size(), rootNode.children().size(), label);
                for (int k = 0; k < ref.ingredients().size(); k++) {
                    assertEquals(ref.ingredients().get(k).count * batches, rootNode.children().get(k).needed(), label);
                }
            }
        }
    }

    @Test
    void expectedBatchRootPublishesNetGuaranteedOutputInJson() throws Exception {
        Recipe g = Recipe.forgeWithExpectedYield(-77, 19745, craft.ExpectedYield.of("18.92", 10, 40),
                List.of(new Ingredient(19748, 250), new Ingredient(19745, 1)));
        var project = new craft.ForgeProjectPlanner(List.of(g)).plan(g, 2, true,
                craft.ForgeProjectPlanner.Inventory.shared(Map.of(19748, 1000L, 19745, 1L)),
                craft.ForgeProjectPlanner.Context.NONE, Map.of(), Map.of(19745, new PriceQuote(100, 110), 19748, new PriceQuote(1, 2)));
        var data = new CraftingProfitService.ForgeProjectData(project, false, true, 2, new HashMap<>(), Map.of(), true);
        var dto = MysticForgeApiController.toProject(data, null);
        assertEquals("EXPECTED", dto.outcome());
        assertEquals("OUTPUT_QUANTITY", dto.targetKind());
        assertEquals(2L, dto.batches());
        assertTrue(project.complete(), project.incompleteReason());
        assertEquals(19L, dto.guaranteedOutput());
        assertTrue(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(dto).contains("\"guaranteedOutput\":19"));
    }

    // ---- full-path equipment economics: wallet Notes, conditionality, combined range (issue 378) ----

    private static final craft.ForgeSettings VALUE_OWN = new craft.ForgeSettings(craft.ForgeSettings.PriceMode.INSTANT_BUY, true, true,
            craft.ForgeSettings.DailyMode.CRAFT, true, craft.ForgeSettings.ReduceMode.YES);

    private static web.dto.MysticForgeDtos.Project notesProject(long wallet, Map<Integer, PriceQuote> tp) {
        Recipe root = new Recipe(-7, 900, 1, 0, "", List.of(new Ingredient(5001, 1)),
                List.of(new craft.CurrencyRequirement(61, 30)), RecipeSource.MYSTIC_FORGE);
        Recipe a = new Recipe(15120, 104934, 1, 0, "Artificer", List.of(new Ingredient(5003, 4)));
        Recipe b = new Recipe(15131, 104934, 1, 0, "Artificer", List.of(new Ingredient(5002, 4)));
        var planner = new craft.ForgeProjectPlanner(List.of(root, a, b));
        var project = planner.plan(root, 1, false, craft.ForgeProjectPlanner.Inventory.shared(Map.of()),
                craft.ForgeProjectPlanner.Context.NONE, Map.of(61, wallet), tp, VALUE_OWN);
        return MysticForgeApiController.toProject(new CraftingProfitService.ForgeProjectData(
                project, false, false, 1, new HashMap<>(), tp, true), null);
    }

    @Test
    void walletNotesAreSubtractedOnceAtTheEstimateAndGeneratedNotesAreNotValuedAgain() {
        Map<Integer, PriceQuote> tp = Map.of(5001, new PriceQuote(1, 100), 5002, new PriceQuote(1, 100), 5003, new PriceQuote(1, 10),
                900, new PriceQuote(1000, 2000));
        var wallet = notesProject(30, tp); // 30 wallet Notes valued at 40c / 150 Notes = 8c
        assertEquals(8L, wallet.notes().estimateCopper());
        assertEquals(850L, wallet.economics().expectedNetProceedsCopper());
        assertEquals(750L, wallet.economics().marginOnShoppingCopper(), "bought cash only");
        assertEquals(742L, wallet.economics().marginCopper(), "850 - 100 bought - 8 valued wallet Notes");
        assertEquals(2000L - 108L, wallet.comparison().savingsCopper());
        assertFalse(wallet.economics().conditional(), "Notes valued and nothing else unvalued");
        var generated = notesProject(0, tp); // one 150-Note container crafted: 4 x 10c charged through its inputs only
        assertEquals(1, generated.notes().containersCrafted());
        assertEquals(710L, generated.economics().marginCopper(), "850 - (100 + 40 container inputs), no second Note value");
        assertEquals(2000L - 140L, generated.comparison().savingsCopper());
    }

    @Test
    void unavailableWalletNoteEstimateMakesTheFullMarginAndSavingsUnavailableNeverFree() {
        Map<Integer, PriceQuote> tp = Map.of(5001, new PriceQuote(1, 100), 900, new PriceQuote(1000, 2000));
        var dto = notesProject(30, tp);
        assertNull(dto.notes().estimateCopper());
        assertEquals(750L, dto.economics().marginOnShoppingCopper());
        assertNull(dto.economics().marginCopper());
        assertNull(dto.comparison().savingsCopper());
        assertTrue(dto.economics().conditional());
        assertTrue(dto.comparison().conditional());
    }

    @Test
    void fullyPricedExpandedGiftPathIsNotConditionalButUnvaluedCurrencyIs() {
        Recipe gift = new Recipe(-50, 6000, 1, 0, "", List.of(new Ingredient(5001, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        Recipe t = new Recipe(-51, 900, 1, 0, "", List.of(new Ingredient(6000, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        Map<Integer, PriceQuote> tp = Map.of(5001, new PriceQuote(1, 100), 900, new PriceQuote(1000, 2000));
        var project = new craft.ForgeProjectPlanner(List.of(gift, t)).plan(t, 1, false,
                craft.ForgeProjectPlanner.Inventory.shared(Map.of()), craft.ForgeProjectPlanner.Context.NONE, Map.of(), tp, VALUE_OWN);
        var dto = MysticForgeApiController.toProject(new CraftingProfitService.ForgeProjectData(
                project, false, false, 1, new HashMap<>(), tp, true), null);
        assertEquals(750L, dto.economics().marginCopper());
        assertFalse(dto.economics().conditional(), "expanded priced gift path: no structural conditional from the untradeable gift");
        Recipe gift2 = new Recipe(-52, 6000, 1, 0, "", List.of(new Ingredient(5001, 1)),
                List.of(new craft.CurrencyRequirement(23, 5)), RecipeSource.MYSTIC_FORGE);
        var project2 = new craft.ForgeProjectPlanner(List.of(gift2, t)).plan(t, 1, false,
                craft.ForgeProjectPlanner.Inventory.shared(Map.of()), craft.ForgeProjectPlanner.Context.NONE, Map.of(23, 0L), tp, VALUE_OWN);
        var dto2 = MysticForgeApiController.toProject(new CraftingProfitService.ForgeProjectData(
                project2, false, false, 1, new HashMap<>(), tp, true), null);
        assertTrue(dto2.economics().conditional(), "an unvalued Spirit Shard requirement stays conditional");
    }

    /** Each subtotal is within 2^53-1 but their combination is not; bid-only output, no ask/comparison needed. */
    @Test
    void combinedDeductionOverflowStopsThroughTheControllerPathWithSafeSubfactsKept() {
        Recipe t = new Recipe(-60, 900, 1, 0, "", List.of(new Ingredient(5001, 1), new Ingredient(5002, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        Map<Integer, PriceQuote> tp = Map.of(5001, new PriceQuote(null, 9_000_000), 5002, new PriceQuote(9_000_000, null),
                900, new PriceQuote(10, null));
        var project = new craft.ForgeProjectPlanner(List.of(t)).plan(t, 1_000_000_000L, false,
                new craft.ForgeProjectPlanner.Inventory(Map.of(5002, 1_000_000_000), Map.of(), Map.of()),
                craft.ForgeProjectPlanner.Context.NONE, Map.of(), tp, VALUE_OWN);
        assertTrue(project.complete(), "the planner alone sees only safe subtotals");
        assertEquals(9_000_000_000_000_000L, project.knownCopper());
        assertEquals(7_650_000_000_000_000L, project.ownValue().knownCopper(), "9e15 gross owned value less the 15% fee");
        var dto = MysticForgeApiController.toProject(new CraftingProfitService.ForgeProjectData(
                project, false, false, 1_000_000_000L, new HashMap<>(), tp, true), null);
        assertFalse(dto.complete());
        assertEquals("quantity exceeds the supported range", dto.incompleteReason());
        assertNull(dto.guaranteedOutput());
        assertTrue(dto.goldCostPartial());
        assertNull(dto.economics().marginCopper());
        assertEquals(8_500_000_000L, dto.economics().expectedNetProceedsCopper(), "safe unit/subtotal facts stay");
        assertEquals(9_000_000_000_000_000L, dto.knownGoldCopper());
    }

    @Test
    void consumedOwnValueOverflowThroughTheControllerPathIsAnIncompleteProject() {
        Recipe t = new Recipe(-61, 900, 1, 0, "", List.of(new Ingredient(5002, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        Map<Integer, PriceQuote> tp = Map.of(5002, new PriceQuote(9_000_000, null), 900, new PriceQuote(10, 20));
        var project = new craft.ForgeProjectPlanner(List.of(t)).plan(t, 2_000_000_000L, false,
                new craft.ForgeProjectPlanner.Inventory(Map.of(5002, 2_000_000_000), Map.of(), Map.of()),
                craft.ForgeProjectPlanner.Context.NONE, Map.of(), tp, VALUE_OWN);
        var dto = MysticForgeApiController.toProject(new CraftingProfitService.ForgeProjectData(
                project, false, false, 2_000_000_000L, new HashMap<>(), tp, true), null);
        assertFalse(dto.complete());
        assertNull(dto.guaranteedOutput());
        assertNull(dto.economics().marginCopper());
        assertNull(dto.comparison().savingsCopper());
    }
    @Test
    void unsafePerItemOwnedValueIsNullOnTheWireWhileSafeSiblingStaysExact() {
        Recipe t = new Recipe(-62, 900, 1, 0, "", List.of(new Ingredient(5002, 2_000_000_001), new Ingredient(5003, 3)),
                List.of(), RecipeSource.MYSTIC_FORGE);
        Map<Integer, PriceQuote> tp = Map.of(5002, new PriceQuote(2_000_000_001, null), 5003, new PriceQuote(5, null),
                900, new PriceQuote(10, 20));
        var project = new craft.ForgeProjectPlanner(List.of(t)).plan(t, 1, false,
                new craft.ForgeProjectPlanner.Inventory(Map.of(5002, 2_000_000_001, 5003, 3), Map.of(), Map.of()),
                craft.ForgeProjectPlanner.Context.NONE, Map.of(), tp, VALUE_OWN);
        var dto = MysticForgeApiController.toProject(new CraftingProfitService.ForgeProjectData(
                project, false, false, 1, new HashMap<>(), tp, true), null);
        assertFalse(dto.complete());
        assertNull(dto.guaranteedOutput());
        assertNull(dto.economics().marginCopper());
        var unsafe = dto.ownedItems().stream().filter(o -> o.item().itemId() == 5002).findFirst().orElseThrow();
        var safe = dto.ownedItems().stream().filter(o -> o.item().itemId() == 5003).findFirst().orElseThrow();
        assertEquals(2_000_000_001L, unsafe.count(), "safe unit fact stays");
        assertNull(unsafe.valueCopper(), "unavailable, not 0 and not a rounded 4e18");
        assertEquals(13L, safe.valueCopper(), "15 gross less the 15% fee");
        assertTrue(dto.ownedItems().stream().allMatch(o -> o.valueCopper() == null || o.valueCopper() <= 9_007_199_254_740_991L));
    }

    /** The item-menu sets: Forge output only, Forge ingredient only, crafting only, in none; public data, cacheable. */
    @Test
    void menuItemSetsSeparateForgeAndCraftingMembership() throws Exception {
        Recipe bow = new Recipe(-1, 500, 1, 0, "", List.of(new Ingredient(700, 1), new Ingredient(800, 2)),
                List.of(), RecipeSource.MYSTIC_FORGE);
        Recipe promo = Recipe.forgeWithExpectedYield(-2, 600, craft.ExpectedYield.of("18.92", 10, 40),
                List.of(new Ingredient(810, 1)));
        List<Recipe> ordinary = List.of(
                new Recipe(10, 700, 1, 0, "", List.of(new Ingredient(900, 1)), List.of(), RecipeSource.ORDINARY),
                new Recipe(11, 900, 1, 0, "", List.of(new Ingredient(950, 1)), List.of(), RecipeSource.ORDINARY),
                new Recipe(12, 950, 1, 0, "", List.of(new Ingredient(960, 1)), List.of(), RecipeSource.ORDINARY),
                new Recipe(-3, 970, 1, 0, "", List.of(new Ingredient(971, 1)), List.of(), RecipeSource.MYSTIC_FORGE));
        var controller = new MysticForgeApiController(null, null, () -> new MysticForgeCatalog(List.of(bow, promo), 0, "test"),
                new TpPriceRepository(), () -> ordinary);

        var response = controller.menuItems();
        var sets = response.getBody();

        assertTrue(sets.forgeItemIds().containsAll(List.of(500, 600)), "Forge output only");
        assertTrue(sets.forgeItemIds().contains(800), "Forge ingredient only");
        // STORY-CRAFT-453: expected-yield and Clover reference rows now carry their direct ingredient ids, so the search
        // finds them and the menu set (which mirrors the search) lists them.
        assertTrue(sets.forgeItemIds().contains(810), "ingredient of an expected-yield row: the Forge search finds it");
        var cloverIngredient = craft.ForgeReferenceRecipes.all().get(0).ingredients().get(0).itemId;
        assertTrue(sets.forgeItemIds().contains(cloverIngredient), "ingredient of a Clover reference row: searchable");
        assertTrue(sets.forgeItemIds().containsAll(List.of(700, 900, 950)), "Full material list items");
        assertFalse(sets.forgeItemIds().contains(960), "below the list depth and in no Forge recipe");
        assertFalse(sets.forgeItemIds().contains(999));
        assertTrue(sets.craftingItemIds().containsAll(List.of(700, 900, 950, 960)), "crafting output and ingredient");
        assertFalse(sets.craftingItemIds().contains(800), "Forge-only ingredient is not a crafting item");
        assertFalse(sets.craftingItemIds().contains(500));
        assertFalse(sets.craftingItemIds().contains(970), "Forge-source graph rows are not crafting recipes");
        assertFalse(sets.craftingItemIds().contains(999));
        assertTrue(response.getHeaders().getCacheControl().contains("public"));
        assertSame(sets, controller.menuItems().getBody(), "memoised while catalogue and graph are unchanged");
    }

    @Test
    void ingredientSearchKeepsTheNamesOfNestedItemsTheCatalogueDoesNotListFromTheStoredItems() throws Exception {
        Recipe bow = new Recipe(-9, 500, 1, 0, "", List.of(new Ingredient(46738, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        var catalog = new MysticForgeCatalog(List.of(bow), 0, "t");
        var controller = new MysticForgeApiController(null, null, () -> catalog, new TpPriceRepository() {
            @Override public Map<Integer, PriceQuote> loadCurrentTradeableQuotes(Set<Integer> ids) { return Map.of(); }
        }, null, List::of, ids -> Map.of(46738, new repo.ItemRepository.ItemInfo(46738, "Deldrimor Steel Ingot", null)));
        var row = controller.recipes().recipes().stream().filter(r -> r.recipeId() == -9).findFirst().orElseThrow();
        assertTrue(row.ingredientNames().contains("Deldrimor Steel Ingot"), row.ingredientNames().toString());
    }
}
