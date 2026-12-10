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
        return classify(forge, storage).get(target.recipeId);
    }

    @Test
    void allBasicIsCompactAndAnIngredientWithoutProducerIsBasic() {
        assertEquals(COMPACT, layout(forge(1, 100, 1, 2), List.of(), Set.of()));
    }

    @Test
    void storageItemWithItsOwnForgePromotionIsStillBasic() {
        assertEquals(COMPACT, layout(forge(1, 100, 1, 2), List.of(), Set.of(2), forge(2, 2, 3, 4), forge(3, 3, 5)));
    }

    @Test
    void anIngredientMadeOnlyByOrdinaryCraftingIsBasic() {
        assertEquals(COMPACT, layout(forge(1, 100, 2), List.of(ordinary(10, 2, 3, 4), ordinary(11, 3, 5)), Set.of()));
    }

    @Test
    void oneIngredientNeedingOneForgeStepFromBasicIngredientsIsCompactWithStep() {
        assertEquals(COMPACT_WITH_STEP, layout(forge(1, 100, 1, 2), List.of(), Set.of(), forge(2, 2, 3, 4)));
    }

    @Test
    void aForgeProducerWhoseIngredientNeedsAnotherForgeStepIsFull() {
        assertEquals(FULL, layout(forge(1, 100, 2), List.of(), Set.of(), forge(2, 2, 3), forge(3, 3, 4)));
    }

    @Test
    void anyBasicOnlyForgeProducerIsEnough() {
        assertEquals(COMPACT_WITH_STEP,
                layout(forge(1, 100, 2), List.of(), Set.of(), forge(2, 2, 3), forge(3, 3, 4), forge(4, 2, 5)));
    }

    @Test
    void twoForgeMadeIngredientsAreFull() {
        assertEquals(FULL, layout(forge(1, 100, 2, 3), List.of(), Set.of(), forge(2, 2, 9), forge(3, 3, 9)));
    }

    @Test
    void aColourSwapCycleOfThreeEssencesIsCompact() {
        Recipe a = forge(1, 1, 2);
        Recipe b = forge(2, 2, 3);
        Recipe c = forge(3, 3, 1);
        assertEquals(COMPACT, layout(a, List.of(), Set.of(), b, c));
        assertEquals(COMPACT, layout(b, List.of(), Set.of(), a, c));
    }

    @Test
    void aCycleThatLeavesTheOutputAlsoClosesThroughABasicIngredientsRecipe() {
        // out <- X <- (Y | basic 9); Y <- out: the Y producer of X is a cycle, the basic one is not.
        assertEquals(COMPACT_WITH_STEP, layout(forge(1, 100, 2), List.of(), Set.of(), forge(2, 2, 3), forge(3, 2, 9), forge(4, 3, 100)));
    }

    @Test
    void selfReferentialPromotionProducerIsIgnored() {
        assertEquals(COMPACT, layout(forge(1, 100, 2), List.of(), Set.of(), forge(2, 2, 2, 3)));
    }

    @Test
    void unknownQuantityAndRandomProducersAreIgnored() {
        Recipe unknown = Recipe.forgeUnknownQuantity(-51, 3, 1, ings(9));
        Recipe random = Recipe.forgeRandomItem(-52, 4, 1, List.of(4, 5), ings(9));
        assertEquals(COMPACT, layout(forge(1, 100, 3, 4), List.of(), Set.of(), unknown, random));
    }

    @Test
    void categoryIngredientCountsAsBasic() {
        Recipe withCategory = forge(1, 100, 1).withCategories(List.of(new CategoryRequirement("Charm", 3, "Charm")));
        assertEquals(COMPACT, layout(withCategory, List.of(), Set.of()));
    }

    @Test
    void apiRowsCarryTheLayoutReferenceRowsAreCompactAndTheMemoReadsStorageOnce() throws Exception {
        Recipe frost = forge(1, 100, 2, 3);
        Recipe two = forge(2, 2, 9);
        Recipe three = forge(3, 3, 9);
        List<Recipe> graph = List.of(ordinary(10, 2, 9));
        AtomicInteger storageReads = new AtomicInteger();
        var controller = new MysticForgeApiController(null, null, () -> new MysticForgeCatalog(List.of(frost, two, three), 0, "t"),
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
