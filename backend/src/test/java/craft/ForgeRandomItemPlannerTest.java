package craft;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** A random-item Forge recipe is planned like an unknown quantity: inputs only, never a producer (STORY-CRAFT-434). */
class ForgeRandomItemPlannerTest {

    private static final int OUT = 1000, OTHER = 1001, A = 2000, B = 2001;

    private static final Recipe RANDOM = Recipe.forgeRandomItem(-1, OUT, 1, List.of(OUT, OTHER),
            List.of(new Ingredient(A, 2), new Ingredient(B, 1)));

    @Test
    void randomItemProjectListsEveryIngredientButClaimsNoOutputOrEconomics() {
        var project = new ForgeProjectPlanner(List.of(RANDOM)).plan(RANDOM, 2, true,
                ForgeProjectPlanner.Inventory.shared(Map.of()), ForgeProjectPlanner.Context.NONE, Map.of(),
                Map.of(A, new PriceQuote(5, 6), B, new PriceQuote(7, 8), OUT, new PriceQuote(900, 1000)));
        assertEquals(2, project.batches());
        assertEquals(List.of(A, B), project.items().stream().map(ForgeProjectPlanner.ItemLine::itemId).sorted().toList());
        assertEquals(4, project.items().stream().filter(l -> l.itemId() == A).findFirst().orElseThrow().missing());
        assertEquals(2, project.items().stream().filter(l -> l.itemId() == B).findFirst().orElseThrow().missing());
        assertEquals(-1, project.guaranteedOutput());
        assertNull(project.economics());
        assertNull(project.seed());
    }

    @Test
    void randomItemIsNeverAProducerOfAnyOfItsPossibleOutputsInsideAnotherProject() {
        Recipe needsBoth = new Recipe(-3, 5000, 1, 0, "", List.of(new Ingredient(OUT, 1), new Ingredient(OTHER, 1)),
                List.of(), RecipeSource.MYSTIC_FORGE);
        var project = new ForgeProjectPlanner(List.of(RANDOM, needsBoth)).plan(needsBoth, 1, true,
                ForgeProjectPlanner.Inventory.shared(Map.of()), ForgeProjectPlanner.Context.NONE, Map.of(), Map.of());
        assertTrue(project.steps().stream().allMatch(s -> s.recipeId() == needsBoth.recipeId), "" + project.steps());
        assertEquals(1, project.items().stream().filter(l -> l.itemId() == OUT).findFirst().orElseThrow().missing());
    }

    @Test
    void aRandomItemNeedsTwoDistinctOutputsIncludingItsOwn() {
        List<Ingredient> in = List.of(new Ingredient(A, 1));
        assertThrows(IllegalArgumentException.class, () -> Recipe.forgeRandomItem(-1, OUT, 1, List.of(OUT), in));
        assertThrows(IllegalArgumentException.class, () -> Recipe.forgeRandomItem(-1, OUT, 1, List.of(OUT, OUT), in));
        assertThrows(IllegalArgumentException.class, () -> Recipe.forgeRandomItem(-1, OUT, 1, List.of(OTHER, B), in));
    }

    @Test
    void pathItemIdsIncludePossibleOutputsSoTheirMetadataIsRepaired() {
        assertEquals(java.util.Set.of(OUT, OTHER, A, B), new ForgeProjectPlanner(List.of(RANDOM)).pathItemIds(RANDOM));
    }
}
