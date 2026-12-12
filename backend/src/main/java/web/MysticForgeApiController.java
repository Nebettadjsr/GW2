package web;

import application.CachedCraftingProfitService;
import application.CraftingProfitService;
import craft.ExpectedYield;
import craft.ForgeProjectPlanner;
import craft.ForgeReferenceRecipes;
import craft.MysticForgeCatalog;
import craft.PriceQuote;
import craft.Recipe;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import parser.MysticForgeCatalogLoader;
import repo.ItemRepository;
import repo.tp.TpPriceRepository;
import web.dto.CalculationFreshnessDto;
import web.dto.MysticForgeDtos.*;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Mystic Forge HTTP contract. {@code GET /api/mystic-forge/recipes} is a public, cheap catalogue: bundled recipe
 * metadata, cached item names/icons/types and cached output quotes - no planner, no inventory, no account read, no
 * upstream call. {@code POST /api/mystic-forge/project} plans exactly one selected target for the verified session's
 * account (see {@link CachedCraftingProfitService#forgeProject}); the account is never a body parameter.
 */
@RestController
@RequestMapping("/api/mystic-forge")
public class MysticForgeApiController {
    /** Upper bound on a requested target quantity/batch count (checked planning handles it without per-unit loops). */
    public static final long MAX_TARGET = 1_000_000_000L;
    static final int SPIRIT_SHARD = 23;

    private final CachedCraftingProfitService profitService;
    private final web.access.AccountAccessHttp accessHttp;
    private final Supplier<MysticForgeCatalog> catalog;
    private final TpPriceRepository tp;
    private final application.TradingPostRefreshCoordinator priceRefresh;
    /** Public ordinary recipes (the shared crafting graph) that the Full material list expands into; never account data. */
    private final ThrowingSupplier<List<Recipe>> ordinaryRecipes;

    /** Item rows for nested ordinary items the catalogue does not list (a database read). */
    private final application.ForgeCatalogItems.StoredItems<java.sql.SQLException> storedItems;

    /** Item ids of the material storage catalogue; read only when the detail-layout memo misses. */
    private final ThrowingSupplier<Set<Integer>> storageItemIds;

    @FunctionalInterface
    interface ThrowingSupplier<T> { T get() throws Exception; }

    @Autowired
    public MysticForgeApiController(CachedCraftingProfitService profitService, web.access.AccountAccessHttp accessHttp,
                                    application.TradingPostRefreshCoordinator priceRefresh,
                                    repo.CraftingGraphCache graphCache) {
        this(profitService, accessHttp, MysticForgeCatalogLoader::bundled, new TpPriceRepository(),
                priceRefresh, () -> graphCache.load().getRecipes(), new ItemRepository()::loadItems,
                new repo.MaterialStorageRepository()::loadStorageItemIds);
    }

    public MysticForgeApiController(CachedCraftingProfitService profitService, web.access.AccountAccessHttp accessHttp,
                                    application.TradingPostRefreshCoordinator priceRefresh) {
        this(profitService, accessHttp, MysticForgeCatalogLoader::bundled, new TpPriceRepository(),
                priceRefresh, List::of, new ItemRepository()::loadItems);
    }

    MysticForgeApiController(CachedCraftingProfitService profitService, web.access.AccountAccessHttp accessHttp,
                             Supplier<MysticForgeCatalog> catalog, TpPriceRepository tp) {
        this(profitService, accessHttp, catalog, tp, (application.TradingPostRefreshCoordinator) null);
    }

    MysticForgeApiController(CachedCraftingProfitService profitService, web.access.AccountAccessHttp accessHttp,
                             Supplier<MysticForgeCatalog> catalog, TpPriceRepository tp,
                             application.TradingPostRefreshCoordinator priceRefresh) {
        this(profitService, accessHttp, catalog, tp, priceRefresh, List::of);
    }

    MysticForgeApiController(CachedCraftingProfitService profitService, web.access.AccountAccessHttp accessHttp,
                             Supplier<MysticForgeCatalog> catalog, TpPriceRepository tp,
                             ThrowingSupplier<List<Recipe>> ordinaryRecipes) {
        this(profitService, accessHttp, catalog, tp, null, ordinaryRecipes);
    }

    /** Test wiring without a database: no stored item rows. */
    MysticForgeApiController(CachedCraftingProfitService profitService, web.access.AccountAccessHttp accessHttp,
                             Supplier<MysticForgeCatalog> catalog, TpPriceRepository tp,
                             application.TradingPostRefreshCoordinator priceRefresh,
                             ThrowingSupplier<List<Recipe>> ordinaryRecipes) {
        this(profitService, accessHttp, catalog, tp, priceRefresh, ordinaryRecipes, ids -> Map.of());
    }

    /** Test wiring without a database: no material storage items. */
    MysticForgeApiController(CachedCraftingProfitService profitService, web.access.AccountAccessHttp accessHttp,
                             Supplier<MysticForgeCatalog> catalog, TpPriceRepository tp,
                             application.TradingPostRefreshCoordinator priceRefresh,
                             ThrowingSupplier<List<Recipe>> ordinaryRecipes,
                             application.ForgeCatalogItems.StoredItems<java.sql.SQLException> storedItems) {
        this(profitService, accessHttp, catalog, tp, priceRefresh, ordinaryRecipes, storedItems, Set::of);
    }

    /** Full wiring; package-private for tests. */
    MysticForgeApiController(CachedCraftingProfitService profitService, web.access.AccountAccessHttp accessHttp,
                                    Supplier<MysticForgeCatalog> catalog, TpPriceRepository tp,
                                    application.TradingPostRefreshCoordinator priceRefresh,
                                    ThrowingSupplier<List<Recipe>> ordinaryRecipes,
                                    application.ForgeCatalogItems.StoredItems<java.sql.SQLException> storedItems,
                                    ThrowingSupplier<Set<Integer>> storageItemIds) {
        this.storageItemIds = storageItemIds;
        this.storedItems = storedItems;
        this.ordinaryRecipes = ordinaryRecipes;
        this.priceRefresh = priceRefresh;
        this.profitService = profitService;
        this.accessHttp = accessHttp;
        this.catalog = catalog;
        this.tp = tp;
    }

    @GetMapping(path = "/recipes", produces = MediaType.APPLICATION_JSON_VALUE)
    public Catalogue recipes() throws Exception {
        MysticForgeCatalog c = catalog.get();
        Set<Integer> ids = new HashSet<>();
        for (Recipe r : c.recipes()) ids.add(r.outputItemId);
        for (var ref : ForgeReferenceRecipes.all()) ids.add(ref.outputItemId());
        Set<Integer> referenceIngredientIds = new HashSet<>();
        for (var ref : ForgeReferenceRecipes.all()) referenceIngredientIds.addAll(directIngredientIds(ref.ingredients()));
        Map<Integer, ItemRepository.ItemInfo> outputInfo = application.ForgeCatalogItems.infos(c, ids);
        var tiles = ForgeRecipePaths.tiles(c.recipes(), r -> ForgeRecipePaths.tileKey(
                category(outcome(r), pageOf(c, r), outputInfo.get(r.outputItemId)), outputInfo.get(r.outputItemId), r.outputItemId));
        var paths = ForgeRecipePaths.differences(tiles);
        Set<Integer> pathItemIds = new HashSet<>();
        paths.values().forEach(ingredients -> ingredients.forEach(ingredient -> pathItemIds.add(ingredient.itemId)));
        Map<Integer, Set<Integer>> listItems = new java.util.HashMap<>();
        Map<Integer, Set<Integer>> listCurrencies = new java.util.HashMap<>();
        collectMaterialListIds(c.recipes(), listItems, listCurrencies);
        Set<Integer> metadataIds = new HashSet<>(ids);
        metadataIds.addAll(pathItemIds);
        for (Recipe r : c.recipes()) metadataIds.addAll(r.possibleOutputs);
        listItems.values().forEach(metadataIds::addAll);
        metadataIds.addAll(referenceIngredientIds);
        Map<Integer, ItemRepository.ItemInfo> info = application.ForgeCatalogItems.infos(c, metadataIds, storedItems);
        Map<Integer, ForgeRecipePaths.PathLabel> labels = ForgeRecipePaths.labels(tiles, paths, info, r -> {
            String page = pageOf(c, r);
            return page == null ? null : page.split("#")[0];
        });
        Map<Integer, PriceQuote> quotes = tp.loadCurrentTradeableQuotes(ids);
        Map<Integer, String> layouts = detailLayouts(c);
        Map<Integer, Integer> largestNeeds = largestForgeNeeds(c);
        List<RecipeRow> rows = new ArrayList<>();
        for (Recipe r : c.recipes()) {
            ExpectedYield y = r.expectedYield;
            MysticForgeCatalog.Provenance p = c.provenance(r.recipeId);
            String outcome = outcome(r);
            rows.add(row(r.recipeId, r.outputItemId, outcome, r.outputCount,
                    y == null ? null : y.mean().toPlainString(), y == null ? null : y.max(), r.ingredients.size(),
                    p == null ? null : p.page(), p == null ? null : p.revision(), p == null ? null : p.wikiUrl(), info, quotes,
                    labels.get(r.recipeId),
                    ingredientNames(listItems.get(r.recipeId), listCurrencies.get(r.recipeId), info),
                    searchableIngredientIds(listItems, r.recipeId), y == null ? null : y.meanSource().name(),
                    r.possibleOutputs.stream().map(id -> item(id, info)).toList(),
                    r.categories.stream().map(craft.CategoryRequirement::name).toList(),
                    layouts.get(r.recipeId), expectedAmounts(y), largestNeeds.get(r.outputItemId)));
        }
        for (var ref : ForgeReferenceRecipes.all()) {
            rows.add(row(ref.recipeId(), ref.outputItemId(), "REFERENCE_RANDOM", 0, null, null, ref.ingredients().size(),
                    ForgeReferenceRecipes.SOURCE_PAGE, ref.revision(), null, info, quotes,
                    referencePath(ref.possibleOutputs() == 1 ? "Single-Clover recipe" : "Ten-Clover recipe"),
                    ingredientNames(directIngredientIds(ref.ingredients()), Set.of(), info),
                    List.copyOf(directIngredientIds(ref.ingredients())), null, List.of(), List.of(),
                    ForgeDetailLayout.COMPACT.name(), null, largestNeeds.get(ref.outputItemId())));
        }
        // Prices stay live: stale or missing tradeable quotes are demanded on the shared run (best effort; the rows are
        // served from the cache either way) and the response is "completing" so the client rereads the refreshed quotes.
        // Item data is never completed: it comes from the catalogue.
        boolean completing = false;
        if (priceRefresh != null) {
            try {
                Set<Integer> demand = tp.staleOrMissingTradeable(ids);
                if (!demand.isEmpty()) {
                    priceRefresh.requireItems(demand, null);
                    completing = true;
                }
            } catch (Exception unavailable) {
                completing = true; // unknown, not fresh: the client's bounded rereads (and Retry) check again
            }
        }
        return new Catalogue(c.status(), c.source(), c.license(), c.recipes().size(), ForgeReferenceRecipes.all().size(), rows,
                completing);
    }

    /** Memo of the detail layouts (recipeId to layout): valid for the same catalogue fingerprint and graph list. */
    private record LayoutMemo(String fingerprint, List<Recipe> graphRecipes, Map<Integer, String> layouts) { }
    private volatile LayoutMemo layoutMemo;

    /** Computed once per catalogue and graph; the storage ids are read only on a miss and a failed read is not memoized. */
    private Map<Integer, String> detailLayouts(MysticForgeCatalog c) throws Exception {
        List<Recipe> graph = ordinaryRecipes.get();
        LayoutMemo memo = layoutMemo;
        if (memo != null && memo.fingerprint().equals(c.fingerprint()) && memo.graphRecipes() == graph) return memo.layouts();
        Map<Integer, String> layouts = new java.util.HashMap<>();
        ForgeDetailLayout.classify(c.recipes(), storageItemIds.get())
                .forEach((recipeId, layout) -> layouts.put(recipeId, layout.name()));
        layoutMemo = new LayoutMemo(c.fingerprint(), graph, Map.copyOf(layouts));
        return layouts;
    }

    /** Memo of the largest ingredient count per item: valid for the same catalogue fingerprint. */
    private record NeedMemo(String fingerprint, Map<Integer, Integer> needs) { }
    private volatile NeedMemo needMemo;

    /** Item id to the largest count any catalogue recipe needs of it; computed once per catalogue. */
    private Map<Integer, Integer> largestForgeNeeds(MysticForgeCatalog c) {
        NeedMemo memo = needMemo;
        if (memo != null && memo.fingerprint().equals(c.fingerprint())) return memo.needs();
        Map<Integer, Integer> needs = new java.util.HashMap<>();
        for (Recipe r : c.recipes()) r.ingredients.forEach(i -> needs.merge(i.itemId, i.count, Math::max));
        needMemo = new NeedMemo(c.fingerprint(), Map.copyOf(needs));
        return needs;
    }

    /** Memo of the last item-id sets: valid while the catalogue fingerprint and the (rebuilt-on-invalidate) recipe list are the same. */
    private record MenuMemo(String fingerprint, List<Recipe> graphRecipes, MenuItemSets sets) { }
    private volatile MenuMemo menuMemo;

    /**
     * Public, account-free item-id sets for the item menu: items in a Mystic Forge recipe (output, any ingredient of
     * the recipe, or an item of its Full material list) and items in an ordinary crafting recipe (output or direct
     * ingredient, exactly what the Crafting Profit search matches). Cached with the catalogue and the crafting graph.
     */
    @GetMapping(path = "/menu-items", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<MenuItemSets> menuItems() throws Exception {
        MysticForgeCatalog c = catalog.get();
        List<Recipe> graph = ordinaryRecipes.get();
        MenuMemo memo = menuMemo;
        MenuItemSets sets;
        if (memo != null && memo.fingerprint().equals(c.fingerprint()) && memo.graphRecipes() == graph) {
            sets = memo.sets();
        } else {
            sets = computeMenuItems(c, graph);
            menuMemo = new MenuMemo(c.fingerprint(), graph, sets);
        }
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.maxAge(java.time.Duration.ofMinutes(5)).cachePublic())
                .body(sets);
    }

    /** The ingredient ids a catalogue row carries (and the Forge search matches); shared by rows and the menu sets. */
    private static List<Integer> searchableIngredientIds(Map<Integer, Set<Integer>> listItems, int recipeId) {
        Set<Integer> ids = listItems.get(recipeId);
        return ids == null ? List.of() : List.copyOf(ids);
    }

    private MenuItemSets computeMenuItems(MysticForgeCatalog c, List<Recipe> graph) throws Exception {
        Set<Integer> forge = new java.util.TreeSet<>();
        // Exactly what the Forge search matches in the serialized rows: outputItemId and ingredientIds.
        for (Recipe r : c.recipes()) {
            forge.add(r.outputItemId);
            forge.addAll(r.possibleOutputs);
        }
        for (var ref : ForgeReferenceRecipes.all()) {
            forge.add(ref.outputItemId());
            forge.addAll(directIngredientIds(ref.ingredients()));
        }
        Map<Integer, Set<Integer>> listItems = new java.util.HashMap<>();
        collectMaterialListIds(c.recipes(), listItems, new java.util.HashMap<>());
        for (Recipe r : c.recipes()) forge.addAll(searchableIngredientIds(listItems, r.recipeId));
        Set<Integer> crafting = new java.util.TreeSet<>();
        for (Recipe r : graph) {
            if (r.source != craft.RecipeSource.ORDINARY) continue;
            crafting.add(r.outputItemId);
            for (var i : r.ingredients) crafting.add(i.itemId);
        }
        forge.removeIf(id -> id <= 0);
        crafting.removeIf(id -> id <= 0);
        return new MenuItemSets(List.copyOf(forge), List.copyOf(crafting));
    }

    private static ForgeRecipePaths.PathLabel referencePath(String text) {
        return new ForgeRecipePaths.PathLabel(text, text);
    }

    private static RecipeRow row(int recipeId, int out, String outcome, int count, String mean, Integer max, int kinds,
                                 String page, Long revision, String wikiUrl, Map<Integer, ItemRepository.ItemInfo> info,
                                 Map<Integer, PriceQuote> quotes, ForgeRecipePaths.PathLabel path, List<String> ingredientNames,
                                 List<Integer> ingredientIds, String meanSource,
                                 List<Item> possibleOutputs, List<String> categoryIngredients, String detailLayout,
                                 List<ExpectedAmountDto> expectedAmounts, Integer largestForgeNeed) {
        ItemRepository.ItemInfo it = info.get(out);
        // An unknown quantity or random item has no price: no value is implied.
        PriceQuote q = "UNKNOWN_QUANTITY".equals(outcome) || "RANDOM_ITEM".equals(outcome) ? null : quotes.get(out);
        String type = it == null ? null : it.type;
        String category = category(outcome, page, it);
        return new RecipeRow(recipeId, out, it == null ? null : it.name, it == null ? null : domain.icons.ItemIconUrls.iconUrlFor(out, it.iconUrl), type,
                it == null ? null : it.subtype, category, outcome, count, mean, max,
                q == null || q.buyUnit == null || q.buyUnit <= 0 ? null : q.buyUnit,
                q == null || q.sellUnit == null || q.sellUnit <= 0 ? null : q.sellUnit,
                page, revision, wikiUrl == null ? wiki(it == null ? null : it.name) : wikiUrl, kinds,
                it == null ? null : it.rarity, it == null ? null : it.weightClass,
                path == null ? null : path.label(), path == null ? null : path.title(),
                "MATERIALS".equals(category) ? craft.MaterialTier.of(out) : null, ingredientNames, ingredientIds, meanSource,
                possibleOutputs, categoryIngredients, detailLayout, expectedAmounts, largestForgeNeed);
    }

    /** The browse category of a row; shared with the path labels, which group recipes the way the frontend tiles do. */
    private static String category(String outcome, String page, ItemRepository.ItemInfo it) {
        String type = it == null ? null : it.type;
        boolean gift = page != null && page.startsWith("Gift of ")
                || it != null && it.name != null && it.name.startsWith("Gift of ");
        return gift ? "OTHER"
                : "EXPECTED".equals(outcome) || "REFERENCE_RANDOM".equals(outcome) || "CraftingMaterial".equals(type)
                ? "MATERIALS"
                : "Weapon".equals(type) ? "WEAPONS" : "Armor".equals(type) ? "ARMOR" : "OTHER";
    }

    private static String outcome(Recipe r) {
        return r.unknownQuantity ? "UNKNOWN_QUANTITY" : r.isRandomItem() ? "RANDOM_ITEM" : r.expectedYield != null ? "EXPECTED" : "FIXED";
    }

    private static String pageOf(MysticForgeCatalog c, Recipe r) {
        MysticForgeCatalog.Provenance p = c.provenance(r.recipeId);
        return p == null ? null : p.page();
    }

    private static List<ExpectedAmountDto> projectAmounts(int recipeId) {
        return MysticForgeCatalogLoader.bundled().recipes().stream().filter(r -> r.recipeId == recipeId).findFirst()
                .map(r -> expectedAmounts(r.expectedYield)).orElse(null);
    }

    /** The discrete amounts of a DISCRETE/TYPICAL yield, or null when the recipe has none. */
    private static List<ExpectedAmountDto> expectedAmounts(ExpectedYield y) {
        if (y == null || y.amounts().isEmpty()) return null;
        return y.amounts().stream().map(a -> new ExpectedAmountDto(a.count(),
                a.chance() == null ? null : a.chance().toPlainString(), a.rare(), a.approximate())).toList();
    }

    /**
     * Item ids and currency ids the project's "Full material list" names for each fixed-output recipe, from the same
     * planner tree with progress switched off: structure only, so no prices, owned stock, wallet or account data.
     * The table shows every node below the target, plus the currencies of the second level; a target with no
     * ingredients shows itself. Expected-yield recipes are searched by their direct ingredients instead.
     */
    private void collectMaterialListIds(List<Recipe> recipes, Map<Integer, Set<Integer>> itemIds,
                                        Map<Integer, Set<Integer>> currencyIds) throws Exception {
        List<Recipe> producers = new ArrayList<>(ordinaryRecipes.get());
        producers.addAll(recipes);
        producers.addAll(craft.VendorAcquisitions.forgeProjectRecipes());
        ForgeProjectPlanner planner = new ForgeProjectPlanner(producers);
        for (Recipe r : recipes) {
            if (r.hasExpectedYield()) {
                // Expected-yield roots are searched by their direct ingredients (the material list is sized per project, not per catalogue row).
                itemIds.put(r.recipeId, directIngredientIds(r.ingredients));
                currencyIds.put(r.recipeId, Set.of());
                continue;
            }
            ForgeProjectPlanner.RecipePart tree = planner.recipeTree(r, 1,
                    new ForgeProjectPlanner.Inventory(Map.of(), Map.of(), Map.of()), null, false);
            Set<Integer> items = new java.util.LinkedHashSet<>();
            Set<Integer> currencies = new java.util.LinkedHashSet<>();
            if (tree.children().isEmpty()) items.add(tree.itemId());
            for (var group : tree.children()) {
                collectItems(group, items);
                for (var primary : group.children()) primary.currencies().forEach(cur -> currencies.add(cur.currencyId()));
            }
            itemIds.put(r.recipeId, items);
            currencyIds.put(r.recipeId, currencies);
        }
    }

    private static Set<Integer> directIngredientIds(List<craft.Ingredient> ingredients) {
        Set<Integer> ids = new java.util.LinkedHashSet<>();
        ingredients.forEach(ingredient -> ids.add(ingredient.itemId));
        return ids;
    }

    private static void collectItems(ForgeProjectPlanner.RecipePart part, Set<Integer> out) {
        out.add(part.itemId());
        part.children().forEach(child -> collectItems(child, out));
    }

    private static List<String> ingredientNames(Set<Integer> itemIds, Set<Integer> currencyIds,
                                                Map<Integer, ItemRepository.ItemInfo> info) {
        if (itemIds == null) return List.of();
        Set<String> names = new java.util.LinkedHashSet<>();
        for (int id : itemIds) {
            ItemRepository.ItemInfo it = info.get(id);
            if (it != null && it.name != null && !it.name.isBlank()) names.add(it.name);
        }
        for (int id : currencyIds) names.add(craft.KnownCurrencies.name(id));
        return List.copyOf(names);
    }

    static String currencyWiki(int id, String name) {
        return name.startsWith("Currency ") ? null : wiki(id == SPIRIT_SHARD ? "Spirit Shard" : name);
    }

    static String wiki(String name) {
        return name == null || name.isBlank() ? null : MysticForgeCatalog.wikiUrl(name);
    }

    @PostMapping(path = "/project", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Project> project(@RequestBody(required = false) ProjectRequest request,
                                           HttpServletRequest http) throws Exception {
        if (web.access.AccountAccessHttp.presentedApiKey(http) != null && !accessHttp.isSameOrigin(http)) {
            throw new ForeignOriginException();
        }
        if (request == null || request.recipeId() == null) throw new ApiValidationException("recipeId is required");
        long target = request.target() == null ? 1 : request.target();
        if (target < 1 || target > MAX_TARGET) throw new ApiValidationException("target must be between 1 and " + MAX_TARGET);
        int recipeId = request.recipeId();
        if (recipeId >= 0) throw new ApiValidationException("recipeId must identify a Mystic Forge recipe");

        craft.ForgeSettings settings = settings(request);
        String key = web.access.AccountAccessHttp.presentedApiKey(http);
        var keyed = key == null ? null : new CachedCraftingProfitService.KeyedAdmission(
                web.access.RequestAccountContext.required(http),
                web.access.AccountAccessHttp.presentedSessionId(http).orElseThrow(), key);
        var outcome = profitService.forgeProject(web.access.RequestAccountContext.scopeOf(http), recipeId, target, settings, keyed,
                web.access.RequestAccountContext.required(http));
        if (outcome.unknownRecipe()) throw new ApiValidationException("unknown Mystic Forge recipe");
        var freshness = CalculationFreshnessMapper.toDto(outcome.freshness());
        if (!outcome.hasResult()) {
            // No source ever synchronized: never an empty plan that reads as "nothing needed".
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(new Project(recipeId, null, null, null, target, 0, null, false, "account data not yet available",
                    false, 0, true, List.of(), null, List.of(), List.of(), null, null, null, null, freshness,
                    settingsDto(settings), null, null, 0, null, List.of(), null, null, List.of(), List.of(), null, null, List.of(), List.of(), null, List.of()));
        }
        return ResponseEntity.ok(toProject(outcome.data(), freshness, catalog.get().acquisitions()));
    }

    /** Tile recipe ids per recipe id, valid for the same catalogue fingerprint; the tile key is the frontend's grouping. */
    private record TileMemo(String fingerprint, Map<Integer, String> keys, Map<String, List<Integer>> tiles) { }
    private volatile TileMemo tileMemo;

    private TileMemo tiles(MysticForgeCatalog c) throws Exception {
        TileMemo memo = tileMemo;
        if (memo != null && memo.fingerprint().equals(c.fingerprint())) return memo;
        Set<Integer> ids = new HashSet<>();
        for (Recipe r : c.recipes()) ids.add(r.outputItemId);
        Map<Integer, ItemRepository.ItemInfo> outputInfo = application.ForgeCatalogItems.infos(c, ids);
        Map<Integer, String> keys = new java.util.HashMap<>();
        Map<String, List<Integer>> tiles = new java.util.LinkedHashMap<>();
        for (Recipe r : c.recipes()) {
            String key = ForgeRecipePaths.tileKey(category(outcome(r), pageOf(c, r), outputInfo.get(r.outputItemId)),
                    outputInfo.get(r.outputItemId), r.outputItemId);
            keys.put(r.recipeId, key);
            tiles.computeIfAbsent(key, ignored -> new ArrayList<>()).add(r.recipeId);
        }
        // The reference rows (Mystic Clover) are listed by /recipes and grouped by output item like the frontend does.
        for (var ref : ForgeReferenceRecipes.all()) {
            String key = "reference:" + ref.outputItemId();
            keys.put(ref.recipeId(), key);
            tiles.computeIfAbsent(key, ignored -> new ArrayList<>()).add(ref.recipeId());
        }
        memo = new TileMemo(c.fingerprint(), Map.copyOf(keys), Map.copyOf(tiles));
        tileMemo = memo;
        return memo;
    }

    /**
     * The profit sign of every recipe path of the tile of {@code recipeId}, for the account's own materials left out
     * (use own = No, value own = No, no reduction). A tile with one recipe answers with an unknown sign before any
     * account read. Cached per account, tile and settings in {@link CachedCraftingProfitService#pathMargins}.
     */
    @PostMapping(path = "/path-margins", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<PathMargins> pathMargins(@RequestBody(required = false) PathMarginsRequest request,
                                                   HttpServletRequest http) throws Exception {
        if (web.access.AccountAccessHttp.presentedApiKey(http) != null && !accessHttp.isSameOrigin(http)) {
            throw new ForeignOriginException();
        }
        if (request == null || request.recipeId() == null) throw new ApiValidationException("recipeId is required");
        long target = request.target() == null ? 1 : request.target();
        if (target < 1 || target > MAX_TARGET) throw new ApiValidationException("target must be between 1 and " + MAX_TARGET);
        int recipeId = request.recipeId();
        TileMemo memo = tiles(catalog.get());
        String tileKey = memo.keys().get(recipeId);
        if (tileKey == null) throw new ApiValidationException("recipeId must identify a Mystic Forge recipe");
        List<Integer> tile = memo.tiles().get(tileKey);
        craft.ForgeSettings settings = settings(new ProjectRequest(recipeId, target, request.priceMode(), false, false,
                request.daily(), request.promotions(), craft.ForgeSettings.ReduceMode.NO.name()));
        if (tile.size() < 2) {
            return ResponseEntity.ok(new PathMargins(List.of(new PathMargin(recipeId, null)), null));
        }
        if (ForgeReferenceRecipes.byId(recipeId) != null) {
            // Reference rows carry no Clover economics: every sign is unknown, nothing is captured.
            return ResponseEntity.ok(new PathMargins(tile.stream().map(id -> new PathMargin(id, null)).toList(), null));
        }
        String key = web.access.AccountAccessHttp.presentedApiKey(http);
        var keyed = key == null ? null : new CachedCraftingProfitService.KeyedAdmission(
                web.access.RequestAccountContext.required(http),
                web.access.AccountAccessHttp.presentedSessionId(http).orElseThrow(), key);
        var outcome = profitService.pathMargins(web.access.RequestAccountContext.scopeOf(http), tileKey, tile, target, settings,
                MysticForgeApiController::profitable, keyed, web.access.RequestAccountContext.required(http));
        List<PathMargin> paths = tile.stream().map(id -> new PathMargin(id, outcome.margins() == null ? null : outcome.margins().get(id))).toList();
        return ResponseEntity.ok(new PathMargins(paths, CalculationFreshnessMapper.toDto(outcome.freshness())));
    }

    static craft.ForgeSettings settings(ProjectRequest r) {
        var d = craft.ForgeSettings.DEFAULT;
        return new craft.ForgeSettings(
                enumOf(craft.ForgeSettings.PriceMode.class, r.priceMode(), d.priceMode(), "priceMode"),
                r.useOwn() == null ? d.useOwn() : r.useOwn(), r.valueOwn() == null ? d.valueOwn() : r.valueOwn(),
                enumOf(craft.ForgeSettings.DailyMode.class, r.daily(), d.daily(), "daily"),
                r.promotions() == null ? d.promotions() : r.promotions(),
                enumOf(craft.ForgeSettings.ReduceMode.class, r.reduce(), d.reduce(), "reduce"));
    }

    private static <E extends Enum<E>> E enumOf(Class<E> type, String value, E fallback, String field) {
        if (value == null) return fallback;
        try { return Enum.valueOf(type, value); }
        catch (IllegalArgumentException e) { throw new ApiValidationException(field + " is not a supported value"); }
    }

    static SettingsDto settingsDto(craft.ForgeSettings s) {
        return new SettingsDto(s.priceMode().name(), s.useOwn(), s.valueOwn(), s.daily().name(), s.promotions(), s.reduce().name());
    }

    /** The comparison and economics of one planned project; the one place the margin is computed. */
    private record Economics(Long deduction, ComparisonDto cmp, boolean cmpOverflow, boolean complete, String reason,
                             EconomicsDto econ) { }

    private static Economics economics(CraftingProfitService.ForgeProjectData d, OwnValueDto ownValue,
                                       Map<Integer, ItemRepository.ItemInfo> info) {
        ForgeProjectPlanner.Project p = d.project();
        // Combined full-path deduction (bought + valued wallet Notes + valued own materials): each subtotal is safe, the
        // sum may not be. Range failure is decided independently of any output quote or comparison.
        boolean deductionOverflow = false;
        Long deduction = null;
        if (!d.referenceOnly() && p.complete()) {
            try { deduction = fullPathDeduction(p, ownValue); }
            catch (ArithmeticException overflow) { deductionOverflow = true; }
        }
        ComparisonDto cmp = comparison(d, p, ownValue, deduction, deductionOverflow);
        // A whole-amount buy total beyond the exact range is decided here: the project is incomplete, never a guaranteed result.
        boolean cmpOverflow = deductionOverflow || cmp != null && cmp.outputBuyTotalCopper() == null && cmp.unitBuyCopper() != null;
        boolean complete = p.complete() && !cmpOverflow;
        String reason = cmpOverflow && p.complete() ? "quantity exceeds the supported range" : p.incompleteReason();
        EconomicsDto econ = null;
        if (p.economics() != null && !d.referenceOnly()) {
            var e = p.economics();
            List<Item> unpricedInputs = new ArrayList<>();
            e.unpricedInputItemIds().forEach(id -> unpricedInputs.add(item(id, info)));
            List<CurrencyDto> inputs = new ArrayList<>();
            for (var c : e.currencyInputs()) {
                String cname = craft.KnownCurrencies.name(c.currencyId());
                inputs.add(new CurrencyDto(c.currencyId(), cname, CurrencyIcons.urlFor(c.currencyId()),
                        currencyWiki(c.currencyId(), cname), c.needed(), null, null));
            }
            // Both fixed projects and promotion batches use the actual consumed path. Expected proceeds stay estimates;
            // owned materials and valued wallet Notes enter the deduction exactly once under the selected settings.
            Long net = e.expectedNetProceedsCopper();
            boolean known = net != null && complete && p.unpricedItemIds().isEmpty() && !categoryGap(p);
            Long cash, margin;
            try {
                cash = known ? ForgeProjectPlanner.sub(net, p.knownCopper()) : null;
                // Owner-approved: the displayed margin of every root (fixed or expected yield) uses the selected consumed path.
                margin = known && deduction != null ? ForgeProjectPlanner.sub(net, deduction) : null;
            } catch (ArithmeticException overflow) { cash = null; margin = null; }
            boolean conditionalEcon = fullPathConditional(p, ownValue) || !complete;
            econ = new EconomicsDto(e.outputUnitSellCopper(), e.expectedGrossProceedsCopper(), e.feeCopper(),
                    e.expectedNetProceedsCopper(), e.knownShoppingCopper(),
                    deduction != null ? deduction : p.knownCopper(), inputs, unpricedInputs,
                    cash, margin, conditionalEcon, e.fixedOutput());
        }
        return new Economics(deduction, cmp, cmpOverflow, complete, reason, econ);
    }

    /**
     * The sign of the estimated conditional margin of a planned project: true for a margin of 0 or more (the page
     * colours a 0 margin the same way), false for a loss, null when the margin is unknown.
     */
    static Boolean profitable(CraftingProfitService.ForgeProjectData d) {
        EconomicsDto econ = economics(d, null, d.items()).econ();
        return econ == null || econ.marginCopper() == null ? null : econ.marginCopper() >= 0;
    }

    static Project toProject(CraftingProfitService.ForgeProjectData d, CalculationFreshnessDto freshness) {
        return toProject(d, freshness, Map.of());
    }

    static Project toProject(CraftingProfitService.ForgeProjectData d, CalculationFreshnessDto freshness,
                             Map<Integer, List<craft.ItemAcquisition>> acquisitions) {
        ForgeProjectPlanner.Project p = d.project();
        Map<Integer, ItemRepository.ItemInfo> info = d.items();
        List<ShoppingDto> shopping = new ArrayList<>();
        List<Item> unpriced = new ArrayList<>();
        boolean partialLine = false;
        for (var l : p.items()) {
            if (l.missing() <= 0) continue;
            Long known = null;
            if (l.knownUnitCopper() != null) {
                try { known = ForgeProjectPlanner.mul(l.knownUnitCopper(), l.missing()); }
                catch (ArithmeticException overflow) { known = null; partialLine = true; } // unavailable line total, never a fake exact cost
            }
            shopping.add(new ShoppingDto(item(l.itemId(), info), l.needed(), l.fromOwned(), l.missing(), l.knownUnitCopper(), known,
                    "TRADING_POST", 0, List.of(), null));
        }
        for (var v : p.vendorPurchases()) {
            List<CurrencyCostDto> costs = new ArrayList<>();
            v.currencies().forEach(c -> costs.add(new CurrencyCostDto(c.currencyId(), craft.KnownCurrencies.name(c.currencyId()), c.needed())));
            var line = p.items().stream().filter(l -> l.itemId() == v.itemId()).findFirst().orElse(null);
            // Cash of a vendor buy is real; a currency-only offer has no gold figure (null), never a free purchase.
            shopping.add(new ShoppingDto(item(v.itemId(), info), line == null ? v.units() : line.needed(),
                    line == null ? 0 : line.fromOwned(), v.units(), null, v.copper() > 0 ? v.copper() : null,
                    "VENDOR", v.purchases(), costs, v.hint()));
        }
        p.unpricedItemIds().forEach(id -> unpriced.add(item(id, info)));
        List<CategoryLineDto> categories = p.categories().stream().map(c -> new CategoryLineDto(c.name(), c.needed(), c.perBatch(), c.wikiUrl(), null,
                c.owned(), c.consumed().stream().map(k -> new ConsumedItemDto(item(k.itemId(), info), k.quantity())).toList(),
                c.missing())).toList();
        List<CurrencyDto> cur = new ArrayList<>();
        for (var c : p.currencies()) {
            String cname = craft.KnownCurrencies.name(c.currencyId());
            cur.add(new CurrencyDto(c.currencyId(), cname, CurrencyIcons.urlFor(c.currencyId()), currencyWiki(c.currencyId(), cname),
                    c.needed(), c.owned(), c.missing()));
        }
        SeedDto seed = p.seed() == null ? null : new SeedDto(p.seed().externalSeedUnits(), p.seed().reusedSeedUnits(),
                p.seed().grossGuaranteedOutput(), p.seed().netGuaranteedOutput(),
                p.seed().grossExpectedOutput().stripTrailingZeros().toPlainString(),
                p.seed().netExpectedOutput().stripTrailingZeros().toPlainString());
        OwnValueDto ownValue = null;
        if (p.ownValue() != null) {
            List<Item> unknownOwn = new ArrayList<>();
            p.ownValue().unpricedItemIds().forEach(id -> unknownOwn.add(item(id, info)));
            ownValue = new OwnValueDto(p.ownValue().knownCopper(), unknownOwn);
        }
        Economics ec = economics(d, ownValue, info);
        Long deduction = ec.deduction();
        ComparisonDto cmp = ec.cmp();
        boolean cmpOverflow = ec.cmpOverflow();
        boolean complete = ec.complete();
        String reason = ec.reason();
        EconomicsDto econ = ec.econ();
        NotesDto notes = null;
        if (p.notes() != null && !d.referenceOnly()) {
            var n = p.notes();
            notes = new NotesDto(n.needed(), n.walletKnown(), n.walletUsed(), n.shortfall(), n.containersNeeded(),
                    n.containersCrafted(), n.producedNotes(), n.surplus(), n.producerRecipeId(), n.estimateCopper(),
                    n.estimateIssue(), n.estimate().basisRecipeId(), CraftingRowMapper.variantDtos(n.estimate(), info),
                    n.ownedContainers(), n.ownedNotes(), n.acquireContainers(), n.uncoveredNotes(), n.producerLocked());
        }
        CloverEstimateDto cloverDto = p.clover() == null ? null
                : new CloverEstimateDto(p.clover().missing(), p.clover().attempts(), p.clover().percent());
        String outcome = d.unknownQuantity() ? "UNKNOWN_QUANTITY" : !d.possibleOutputs().isEmpty() ? "RANDOM_ITEM" : d.referenceOnly() ? "REFERENCE_RANDOM"
                : d.batchTarget() ? "EXPECTED" : "FIXED";
        String note = d.unknownQuantity() ? "Random output quantity without known numbers: inputs only; no output, profit or completion is claimed."
                : !d.possibleOutputs().isEmpty() ? "One of several items: inputs only; no output, value, profit or completion is claimed."
                : d.referenceOnly() ? "Random outcome: reference inputs only; no output, profit or completion is claimed."
                : null;
        Long guaranteed = d.referenceOnly() || cmpOverflow || p.guaranteedOutput() < 0 ? null : p.guaranteedOutput();
        return new Project(p.recipeId(), item(p.outputItemId(), info), outcome, "OUTPUT_QUANTITY",
                d.requestedTarget(), p.batches(), guaranteed, complete, reason,
                d.walletKnown(), p.knownCopper(), !p.unpricedItemIds().isEmpty() || categoryGap(p) || !complete || partialLine, unpriced, node(p.tree(), info, d.referenceOnly(), stepPositions(p), acquisitions), shopping,
                cur, note, d.referenceOnly() ? null : seed, econ, notes, freshness, settingsDto(p.settings()), ownValue, cloverDto,
                p.rootOwned(), cmp, p.items().stream().filter(l -> l.fromOwned() > 0)
                        .map(l -> new OwnedItemDto(item(l.itemId(), info), l.fromOwned(),
                                d.ownedLocations().getOrDefault(l.itemId(), List.of()),
                                p.ownValue() == null ? Long.valueOf(0) : p.ownValue().itemCopper().get(l.itemId()))).toList(), recipePart(d.recipeTree(), info, acquisitions),
                d.materialProgress() == null ? null : new MaterialProgressDto(d.materialProgress().percent(),
                        d.materialProgress().estimated(), d.materialProgress().partial()),
                d.baseIngredients().stream().map(ingredient -> new BaseIngredientDto(
                        item(ingredient.itemId, info), ingredient.count)).toList(),
                craft.ForgeCraftingInstructions.of(p).stream().map(instruction -> {
                    var operation = instruction.operation();
                    return new CraftingStepDto(item(operation.itemId(), info), operation.recipeId(),
                            operation.source() == null ? null : operation.source().name(), instruction.crafts(),
                            d.referenceOnly() && instruction.root() ? 0 : instruction.produced(), instruction.toAcquire(), instruction.newSurplus(),
                            operation.disciplines(), operation.hint(), operation.recipeKnown(), operation.performable(),
                            operation.assignedCharacter(), operation.cutoff(), instruction.root(),
                            instruction.ingredients().stream().map(ingredient -> new CraftingIngredientDto(
                                    item(ingredient.itemId(), info), ingredient.quantity())).toList());
                }).toList(), d.referenceOnly() ? null : d.meanSource(), d.wikiUrl(),
                d.possibleOutputs().stream().map(id -> item(id, info)).toList(), categories,
                d.referenceOnly() ? null : projectAmounts(p.recipeId()), acquisitions.getOrDefault(p.outputItemId(), List.of()));
    }

    private static RecipePartDto recipePart(ForgeProjectPlanner.RecipePart part, Map<Integer, ItemRepository.ItemInfo> info,
                                            Map<Integer, List<craft.ItemAcquisition>> acquisitions) {
        if (part == null) return null;
        List<RecipeCurrencyDto> currencies = part.currencies().stream().map(c -> {
            String name = craft.KnownCurrencies.name(c.currencyId());
            return new RecipeCurrencyDto(c.currencyId(), name, CurrencyIcons.urlFor(c.currencyId()),
                    currencyWiki(c.currencyId(), name), c.needed(), c.acquired(), c.progressPercent(),
                    c.coveredByParent(), c.approximate());
        }).toList();
        return new RecipePartDto(item(part.itemId(), info), part.quantity(),
                part.children().stream().map(child -> recipePart(child, info, acquisitions)).toList(), currencies,
                part.copper(), part.attempts(), part.approximate(), part.cutoff(),
                part.acquired(), part.progressPercent(), part.coveredByParent(),
                part.children().isEmpty() ? acquisitions.getOrDefault(part.itemId(), List.of()) : List.of());
    }

    /** Valued wallet Notes (estimate) replace nothing already charged: produced Notes are priced through their inputs. */
    private static Long notesEstimateCopper(ForgeProjectPlanner.Project p) {
        var n = p.notes();
        if (n == null) return 0L;
        if (!n.walletKnown() || n.walletUsed() == null) return null;
        if (n.walletUsed() == 0) return 0L;
        return n.estimateCopper();
    }

    /** null = unavailable (unpriced input, unvalued own material or wallet-Note estimate); throws on a range overflow. */
    private static Long fullPathDeduction(ForgeProjectPlanner.Project p, OwnValueDto own) {
        Long notes = notesEstimateCopper(p);
        if (!p.unpricedItemIds().isEmpty() || categoryGap(p) || notes == null || own != null && !own.unpricedItems().isEmpty()) return null;
        return ForgeProjectPlanner.add(ForgeProjectPlanner.add(p.knownCopper(), notes), own == null ? 0 : own.knownCopper());
    }

    /** A category ingredient with an uncovered remainder: unpriced and never bought. */
    private static boolean categoryGap(ForgeProjectPlanner.Project p) {
        return p.categories().stream().anyMatch(c -> c.missing() > 0);
    }

    /** Unpriced items, non-Note currencies, unavailable Note valuation/uncovered Notes, own-value gaps and Clovers keep a result conditional. */
    private static boolean fullPathConditional(ForgeProjectPlanner.Project p, OwnValueDto own) {
        boolean otherCurrency = p.currencies().stream().anyMatch(c -> c.currencyId() != craft.CurrencyProduction.RESEARCH_NOTE_CURRENCY_ID);
        boolean notesGap = p.notes() != null && (notesEstimateCopper(p) == null || p.notes().uncoveredNotes() > 0);
        boolean ownUnknown = own != null && !own.unpricedItems().isEmpty();
        return otherCurrency || notesGap || ownUnknown || !p.unpricedItemIds().isEmpty() || categoryGap(p) || p.clover() != null;
    }

    private static ComparisonDto comparison(CraftingProfitService.ForgeProjectData d, ForgeProjectPlanner.Project p, OwnValueDto own,
                                            Long deduction, boolean deductionOverflow) {
        if (d.referenceOnly() || d.batchTarget()) return null; // random/batch outputs claim no purchasable output quantity
        PriceQuote q = d.tp().get(p.outputItemId());
        boolean orderMode = p.settings().priceMode() == craft.ForgeSettings.PriceMode.BUY_ORDER;
        Integer buy = q == null ? null : orderMode ? q.buyUnit : q.sellUnit;
        Long unitBuy = buy == null || buy <= 0 ? null : (long) buy;
        Long unitSell = q == null || q.buyUnit == null || q.buyUnit <= 0 ? null : (long) q.buyUnit;
        Long total = null, savings = null;
        boolean conditional = fullPathConditional(p, own) || !p.complete();
        try {
            if (unitBuy != null) {
                total = ForgeProjectPlanner.mul(unitBuy, d.requestedTarget());
                if (deduction != null) savings = ForgeProjectPlanner.sub(total, deduction);
            }
        } catch (ArithmeticException overflow) { total = null; savings = null; }
        if (deductionOverflow) savings = null;
        return new ComparisonDto(unitBuy, unitSell, total, savings, conditional, own == null);
    }

    private static NodeDto node(ForgeProjectPlanner.Node n, Map<Integer, ItemRepository.ItemInfo> info, boolean referenceRoot,
                                Map<Integer, Integer> steps, Map<Integer, List<craft.ItemAcquisition>> acquisitions) {
        if (n == null) return null;
        List<NodeDto> kids = new ArrayList<>();
        n.children().forEach(c -> kids.add(node(c, info, false, steps, acquisitions)));
        // A random reference root claims no output: its nominal quantity is neither needed, owned nor to craft.
        if (referenceRoot) {
            return new NodeDto(item(n.itemId(), info), 0, 0, 0, 0, 0,
                    n.recipeId(), n.source() == null ? null : n.source().name(), n.crafts(), n.minRating(), n.disciplines(),
                    n.cutoff(), kids, n.recipeKnown(), n.performable(), n.assignedCharacter(), n.hint(), 0, 0, null, List.of(), null);
        }
        return new NodeDto(item(n.itemId(), info), n.needed(), n.fromOwned(), n.fromSurplus(), n.toCraft(), n.toAcquire(),
                n.recipeId(), n.source() == null ? null : n.source().name(), n.crafts(), n.minRating(), n.disciplines(),
                n.cutoff(), kids, n.recipeKnown(), n.performable(), n.assignedCharacter(), n.hint(), n.produced(), n.newSurplus(),
                n.recipeId() == null ? null : steps.get(n.recipeId()),
                n.recipeId() == null && kids.isEmpty() ? acquisitions.getOrDefault(n.itemId(), List.of()) : List.of(),
                n.craftState() == null ? null : new CraftInfoDto(
                        java.util.Arrays.stream(n.disciplines().split(",")).map(String::trim).filter(d -> !d.isEmpty()).toList(),
                        n.minRating(), n.craftState().name()));
    }

    private static Map<Integer, Integer> stepPositions(ForgeProjectPlanner.Project p) {
        Map<Integer, Integer> m = new java.util.HashMap<>();
        for (int k = 0; k < p.steps().size(); k++) m.put(p.steps().get(k).recipeId(), k + 1);
        return m;
    }

    private static Item item(int id, Map<Integer, ItemRepository.ItemInfo> info) {
        ItemRepository.ItemInfo it = info.get(id);
        // Same-origin icon route only; the retained ArenaNet source is never forwarded to the browser.
        return new Item(id, it == null ? null : it.name,
                it == null ? null : domain.icons.ItemIconUrls.iconUrlFor(id, it.iconUrl), wiki(it == null ? null : it.name),
                it == null || it.rarity == null || it.rarity.isBlank() ? null : it.rarity);
    }
}
