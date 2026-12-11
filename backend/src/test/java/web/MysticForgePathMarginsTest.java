package web;

import application.CachedCraftingProfitService;
import application.CraftingProfitService.ForgeProjectData;
import craft.ForgeProjectPlanner;
import craft.ForgeSettings;
import craft.Ingredient;
import craft.MysticForgeCatalog;
import craft.PriceQuote;
import craft.Recipe;
import craft.RecipeSource;
import model.AccountScope;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import repo.ItemRepository;
import repo.tp.TpPriceRepository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** STORY-CRAFT-458: the profit sign of every path of a Forge tile, from the same margin the project endpoint returns. */
class MysticForgePathMarginsTest {
    private static final int WEAPON = 1000, ORE = 3000, UNPRICED = 9999;

    private static Recipe forge(int id, List<Ingredient> in) {
        return new Recipe(id, WEAPON, 1, 0, "", in, List.of(), RecipeSource.MYSTIC_FORGE);
    }

    /** The real planner over fixed prices: output sells for 900 (net 765 after the 15% fee), ore costs {@code orePrice}. */
    private static ForgeProjectData planned(Recipe recipe, int orePrice) {
        Map<Integer, PriceQuote> prices = new HashMap<>();
        prices.put(WEAPON, new PriceQuote(900, 1000));
        prices.put(ORE, new PriceQuote(orePrice - 1, orePrice));
        var project = new ForgeProjectPlanner(List.of(recipe)).plan(recipe, 1, false,
                ForgeProjectPlanner.Inventory.shared(Map.of()), ForgeProjectPlanner.Context.NONE, null, prices, ForgeSettings.DEFAULT);
        return new ForgeProjectData(project, false, false, 1, Map.of(), prices, false);
    }

    @Test
    void theSignIsTheSignOfTheProjectEndpointsMarginAndZeroCountsAsProfit() {
        Recipe path = forge(-1, List.of(new Ingredient(ORE, 1)));
        var cheap = planned(path, 100);
        var zero = planned(path, 765);
        var dear = planned(path, 2000);

        assertEquals(665L, MysticForgeApiController.toProject(cheap, null).economics().marginCopper());
        assertEquals(0L, MysticForgeApiController.toProject(zero, null).economics().marginCopper());
        assertEquals(-1235L, MysticForgeApiController.toProject(dear, null).economics().marginCopper());
        assertEquals(true, MysticForgeApiController.profitable(cheap));
        assertEquals(true, MysticForgeApiController.profitable(zero), "a margin of exactly 0 is profit, as the page colours it");
        assertEquals(false, MysticForgeApiController.profitable(dear));
    }

    @Test
    void anUnpricedPathHasNoSign() {
        assertNull(MysticForgeApiController.profitable(planned(forge(-2, List.of(new Ingredient(UNPRICED, 1))), 100)));
    }

    // ---- POST /path-margins ----

    private static MockMvc mvc(List<List<Integer>> calls, Function<Integer, Boolean> sign, Map<Integer, ItemRepository.ItemInfo> items,
                               Recipe... recipes) {
        var service = new CachedCraftingProfitService(null, null, null, null, null, null, null, null) {
            @Override
            public PathMarginsOutcome pathMargins(AccountScope scope, String tileKey, List<Integer> recipeIds, long target,
                                                  ForgeSettings settings, Function<ForgeProjectData, Boolean> unused,
                                                  KeyedAdmission keyed, application.access.AccountContext readContext) {
                calls.add(recipeIds);
                assertEquals(false, settings.useOwn());
                assertEquals(false, settings.valueOwn());
                assertEquals(ForgeSettings.ReduceMode.NO, settings.reduce());
                Map<Integer, Boolean> margins = new LinkedHashMap<>();
                recipeIds.forEach(id -> margins.put(id, sign.apply(id)));
                return new PathMarginsOutcome(margins, null);
            }
        };
        var catalog = ForgeTestCatalogs.withItems(new MysticForgeCatalog(List.of(recipes), 0, "test"), items);
        return MockMvcBuilders.standaloneSetup(new MysticForgeApiController(service, new web.access.AccountAccessHttp(""),
                        () -> catalog, new TpPriceRepository()))
                .defaultRequest(AuthorizedRequests.defaultRequest()).setControllerAdvice(new ApiExceptionHandler()).build();
    }

    private static Map<Integer, ItemRepository.ItemInfo> items() {
        Map<Integer, ItemRepository.ItemInfo> items = new HashMap<>();
        items.put(WEAPON, new ItemRepository.ItemInfo(WEAPON, "Gemstone", null, 0, "Gizmo", null));
        items.put(2000, new ItemRepository.ItemInfo(2000, "Other", null, 0, "Gizmo", null));
        return items;
    }

    @Test
    void everyRecipeOfTheTileIsAnsweredInOrderAndOnlyThatTile() throws Exception {
        List<List<Integer>> calls = new ArrayList<>();
        Recipe a = forge(-1, List.of(new Ingredient(ORE, 1)));
        Recipe b = forge(-2, List.of(new Ingredient(ORE, 2)));
        Recipe c = forge(-3, List.of(new Ingredient(UNPRICED, 1)));
        Recipe other = new Recipe(-4, 2000, 1, 0, "", List.of(new Ingredient(ORE, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        var m = mvc(calls, id -> id == -1 ? Boolean.TRUE : id == -2 ? Boolean.FALSE : null, items(), a, b, c, other);

        m.perform(post("/api/mystic-forge/path-margins").contentType("application/json").content("{\"recipeId\":-2,\"target\":3}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths.length()").value(3))
                .andExpect(jsonPath("$.paths[0].recipeId").value(-1)).andExpect(jsonPath("$.paths[0].profitable").value(true))
                .andExpect(jsonPath("$.paths[1].recipeId").value(-2)).andExpect(jsonPath("$.paths[1].profitable").value(false))
                .andExpect(jsonPath("$.paths[2].recipeId").value(-3)).andExpect(jsonPath("$.paths[2].profitable").doesNotExist());
        assertEquals(List.of(List.of(-1, -2, -3)), calls);
    }

    @Test
    void aSingleRecipeTileAnswersOneEntryWithoutAnyAccountWork() throws Exception {
        List<List<Integer>> calls = new ArrayList<>();
        Recipe a = forge(-1, List.of(new Ingredient(ORE, 1)));
        Recipe other = new Recipe(-4, 2000, 1, 0, "", List.of(new Ingredient(ORE, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        var m = mvc(calls, id -> true, items(), a, other);

        m.perform(post("/api/mystic-forge/path-margins").contentType("application/json").content("{\"recipeId\":-4}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.paths.length()").value(1))
                .andExpect(jsonPath("$.paths[0].recipeId").value(-4));
        assertEquals(List.of(), calls, "no capture, no planning");
    }

    @Test
    void bothCloverReferenceRecipesFormOneTileWithUnknownSigns() throws Exception {
        List<List<Integer>> calls = new ArrayList<>();
        var m = mvc(calls, id -> true, items(), forge(-1, List.of(new Ingredient(ORE, 1))));
        for (int id : new int[] {-1100000001, -1100000002}) {
            m.perform(post("/api/mystic-forge/path-margins").contentType("application/json").content("{\"recipeId\":" + id + "}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.paths.length()").value(2))
                    .andExpect(jsonPath("$.paths[0].recipeId").value(-1100000001))
                    .andExpect(jsonPath("$.paths[1].recipeId").value(-1100000002))
                    .andExpect(jsonPath("$.paths[0].profitable").doesNotExist())
                    .andExpect(jsonPath("$.paths[1].profitable").doesNotExist());
        }
        assertEquals(List.of(), calls, "no capture for reference rows");
    }

    @Test
    void anUnknownRecipeOrBadSettingIsRejected() throws Exception {
        var m = mvc(new ArrayList<>(), id -> true, items(), forge(-1, List.of(new Ingredient(ORE, 1))));
        m.perform(post("/api/mystic-forge/path-margins").contentType("application/json").content("{\"recipeId\":-77}"))
                .andExpect(status().isBadRequest());
        m.perform(post("/api/mystic-forge/path-margins").contentType("application/json").content("{\"recipeId\":-1,\"priceMode\":\"X\"}"))
                .andExpect(status().isBadRequest());
        m.perform(post("/api/mystic-forge/path-margins").contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest());
    }
}
