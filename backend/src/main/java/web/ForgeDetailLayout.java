package web;

import craft.Recipe;
import craft.RecipeSource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * How deep a Forge recipe's detail layout is, from the depth of the recipe rather than its category (owner
 * decision "variant B", see DOMAIN_SPEC, Mystic Forge).
 */
enum ForgeDetailLayout {
    COMPACT, COMPACT_WITH_STEP, FULL;

    /**
     * The one "basic" predicate. Variant B: in the material storage catalogue, or produced by no ordinary and no
     * Forge recipe. Switching to variant A (any Trading Post item is basic) is a change here only.
     */
    private static boolean isBasic(int itemId, Set<Integer> storageItemIds, Map<Integer, List<Recipe>> producers) {
        return storageItemIds.contains(itemId) || !producers.containsKey(itemId);
    }

    /**
     * Layout per Forge recipe id. Producers are ordinary graph recipes and Forge recipes with a known single output;
     * a recipe that has its own output among its ingredients (a promotion) is never a producer. Category
     * ingredients and currencies are not in {@code Recipe.ingredients} and so count as basic.
     */
    static Map<Integer, ForgeDetailLayout> classify(List<Recipe> forgeRecipes, List<Recipe> graph, Set<Integer> storageItemIds) {
        Map<Integer, List<Recipe>> producers = new HashMap<>();
        List<Recipe> candidates = new ArrayList<>(graph.stream().filter(r -> r.source == RecipeSource.ORDINARY).toList());
        forgeRecipes.stream().filter(r -> !r.unknownQuantity && !r.isRandomItem()).forEach(candidates::add);
        for (Recipe r : candidates) {
            if (r.ingredients.stream().noneMatch(i -> i.itemId == r.outputItemId)) {
                producers.computeIfAbsent(r.outputItemId, id -> new ArrayList<>()).add(r);
            }
        }
        Map<Integer, ForgeDetailLayout> layouts = new HashMap<>();
        for (Recipe r : forgeRecipes) {
            Set<Integer> nonBasic = new HashSet<>();
            for (var i : r.ingredients) if (!isBasic(i.itemId, storageItemIds, producers)) nonBasic.add(i.itemId);
            layouts.put(r.recipeId, nonBasic.isEmpty() ? COMPACT
                    : nonBasic.size() == 1 && hasBasicOnlyProducer(nonBasic.iterator().next(), storageItemIds, producers)
                    ? COMPACT_WITH_STEP : FULL);
        }
        return layouts;
    }

    private static boolean hasBasicOnlyProducer(int itemId, Set<Integer> storageItemIds, Map<Integer, List<Recipe>> producers) {
        return producers.get(itemId).stream().anyMatch(p ->
                p.ingredients.stream().allMatch(i -> isBasic(i.itemId, storageItemIds, producers)));
    }
}
