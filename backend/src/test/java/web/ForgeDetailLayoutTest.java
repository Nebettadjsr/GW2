package web;

import craft.CategoryRequirement;
import craft.Ingredient;
import craft.MysticForgeCatalog;
import craft.Recipe;
import craft.RecipeSource;
import org.junit.jupiter.api.Test;
import repo.tp.TpPriceRepository;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static web.ForgeDetailLayout.*;

class ForgeDetailLayoutTest {
    private static Recipe ordinary(int id, int out, int... ingredients) {
        return new Recipe(id, out, 1, 0, "", ings(ingredients));
    }

    private static Recipe forge(int id, int out, int... ingredients) {
        return new Recipe(-id, out, 1, 0, "", ings(ingredients), List.of(), RecipeSource.MYSTIC_FORGE);
    }

    private static List<Ingredient> ings(int... ids) {
        return java.util.Arrays.stream(ids).mapToObj(i -> new Ingredient(i, 1)).toList();
    }

    private static ForgeDetailLayout layout(Recipe target, List<Recipe> graph, Set<Integer> storage, Recipe... otherForge) {
        List<Recipe> forge = new java.util.ArrayList<>(List.of(target));
        forge.addAll(List.of(otherForge));
        return classify(forge, graph, storage).get(target.recipeId);
    }

    @Test
    void allBasicIsCompactAndAnIngredientWithoutProducerIsBasic() {
        assertEquals(COMPACT, layout(forge(1, 100, 1, 2), List.of(), Set.of()));
    }

    @Test
    void storageItemWithARecipeIsStillBasic() {
        assertEquals(COMPACT, layout(forge(1, 100, 1, 2), List.of(ordinary(10, 2, 3, 4), ordinary(11, 3, 5)), Set.of(2)));
    }

    @Test
    void oneNonBasicIngredientWithOneStageProducerIsCompactWithStep() {
        assertEquals(COMPACT_WITH_STEP, layout(forge(1, 100, 1, 2), List.of(ordinary(10, 2, 3, 4)), Set.of()));
    }

    @Test
    void aForgeRecipeCanBeTheOneStageProducer() {
        assertEquals(COMPACT_WITH_STEP, layout(forge(1, 100, 2), List.of(), Set.of(), forge(2, 2, 3)));
    }

    @Test
    void oneNonBasicIngredientWhoseProducersNeedAnotherStageIsFull() {
        List<Recipe> graph = List.of(ordinary(10, 2, 3), ordinary(11, 3, 4));
        assertEquals(FULL, layout(forge(1, 100, 2), graph, Set.of()));
    }

    @Test
    void anyOneStageProducerIsEnough() {
        List<Recipe> graph = List.of(ordinary(10, 2, 3), ordinary(11, 3, 4), ordinary(12, 2, 5));
        assertEquals(COMPACT_WITH_STEP, layout(forge(1, 100, 2), graph, Set.of()));
    }

    @Test
    void twoNonBasicIngredientsAreFull() {
        List<Recipe> graph = List.of(ordinary(10, 2, 9), ordinary(11, 3, 9));
        assertEquals(FULL, layout(forge(1, 100, 2, 3), graph, Set.of()));
    }

    @Test
    void selfReferentialPromotionProducerIsIgnored() {
        assertEquals(COMPACT, layout(forge(1, 100, 2), List.of(ordinary(10, 2, 2, 3)), Set.of()));
        assertEquals(COMPACT, layout(forge(1, 100, 2), List.of(), Set.of(), forge(2, 2, 2, 3)));
    }

    @Test
    void vendorUnknownQuantityAndRandomProducersAreIgnored() {
        Recipe vendor = Recipe.vendor(-50, 2, 1, List.of(), 100);
        Recipe unknown = Recipe.forgeUnknownQuantity(-51, 3, 1, ings(9));
        Recipe random = Recipe.forgeRandomItem(-52, 4, 1, List.of(4, 5), ings(9));
        assertEquals(COMPACT, layout(forge(1, 100, 2, 3, 4), List.of(vendor), Set.of(), unknown, random));
    }

    @Test
    void categoryIngredientCountsAsBasic() {
        Recipe withCategory = forge(1, 100, 1).withCategories(List.of(new CategoryRequirement("Charm", 3, "Charm")));
        assertEquals(COMPACT, layout(withCategory, List.of(), Set.of()));
    }

    @Test
    void apiRowsCarryTheLayoutReferenceRowsAreCompactAndTheMemoReadsStorageOnce() throws Exception {
        Recipe frost = forge(1, 100, 2, 3);
        List<Recipe> graph = List.of(ordinary(10, 2, 9), ordinary(11, 3, 9));
        AtomicInteger storageReads = new AtomicInteger();
        var controller = new MysticForgeApiController(null, null, () -> new MysticForgeCatalog(List.of(frost), 0, "t"),
                new TpPriceRepository() {
                    @Override public Map<Integer, craft.PriceQuote> loadCurrentTradeableQuotes(Set<Integer> ids) { return Map.of(); }
                }, null, () -> graph, ids -> Map.of(), () -> {
                    storageReads.incrementAndGet();
                    return Set.of();
                });

        var rows = controller.recipes().recipes();
        controller.recipes();

        assertEquals("FULL", rows.stream().filter(r -> r.recipeId() == -1).findFirst().orElseThrow().detailLayout());
        var refs = rows.stream().filter(r -> "REFERENCE_RANDOM".equals(r.outcome())).toList();
        assertFalse(refs.isEmpty());
        assertTrue(refs.stream().allMatch(r -> "COMPACT".equals(r.detailLayout())));
        assertEquals(1, storageReads.get(), "storage ids are read once per catalogue and graph");
    }

    @Test
    void aFailedStorageReadPropagatesAndIsNotMemoized() {
        AtomicInteger reads = new AtomicInteger();
        var controller = new MysticForgeApiController(null, null, () -> new MysticForgeCatalog(List.of(forge(1, 100, 2)), 0, "t"),
                new TpPriceRepository() {
                    @Override public Map<Integer, craft.PriceQuote> loadCurrentTradeableQuotes(Set<Integer> ids) { return Map.of(); }
                }, null, List::of, ids -> Map.of(), () -> {
                    reads.incrementAndGet();
                    throw new java.sql.SQLException("down");
                });
        assertThrows(java.sql.SQLException.class, controller::recipes);
        assertThrows(java.sql.SQLException.class, controller::recipes);
        assertEquals(2, reads.get());
    }
}
