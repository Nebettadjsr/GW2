package web;

import craft.Recipe;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * How deep a Forge recipe's detail layout is, from the depth of the recipe rather than its category (owner
 * decision "variant C" of 2026-12-10, see DOMAIN_SPEC, Mystic Forge): only Forge steps make a recipe deep, because the
 * game's crafting station shows the way for ordinary crafting and the Forge shows nothing. Variant A made any Trading
 * Post item basic; variant B counted ordinary crafting recipes as producers too; the owner may switch back.
 */
enum ForgeDetailLayout {
    COMPACT, COMPACT_WITH_STEP, FULL;

    /**
     * Layout per Forge recipe id. Producers are Forge recipes with a known single output; a recipe that has its own
     * output among its ingredients (a promotion) is never a producer. Category ingredients and currencies are not in
     * {@code Recipe.ingredients} and so count as basic, as do vendor purchases.
     */
    static Map<Integer, ForgeDetailLayout> classify(List<Recipe> forgeRecipes, Set<Integer> storageItemIds) {
        Map<Integer, List<Recipe>> producers = new HashMap<>();
        Map<Integer, Set<Integer>> madeFrom = new HashMap<>(); // ingredient item -> items a Forge step makes from it
        for (Recipe r : forgeRecipes) {
            if (r.unknownQuantity || r.isRandomItem() || storageItemIds.contains(r.outputItemId)
                    || r.ingredients.stream().anyMatch(i -> i.itemId == r.outputItemId)) continue;
            producers.computeIfAbsent(r.outputItemId, id -> new ArrayList<>()).add(r);
            for (var i : r.ingredients) madeFrom.computeIfAbsent(i.itemId, id -> new HashSet<>()).add(r.outputItemId);
        }
        Map<Integer, ForgeDetailLayout> layouts = new HashMap<>();
        for (Recipe r : forgeRecipes) {
            Set<Integer> cyclic = leadingBackTo(r.outputItemId, madeFrom);
            Set<Integer> nonBasic = new HashSet<>();
            for (var i : r.ingredients) if (!isBasic(i.itemId, r.outputItemId, storageItemIds, producers, cyclic)) nonBasic.add(i.itemId);
            layouts.put(r.recipeId, nonBasic.isEmpty() ? COMPACT
                    : nonBasic.size() == 1 && hasBasicOnlyProducer(nonBasic.iterator().next(), r.outputItemId, storageItemIds, producers, cyclic)
                    ? COMPACT_WITH_STEP : FULL);
        }
        return layouts;
    }

    /**
     * The items that lead back to {@code output} through Forge producers (the output itself included): a producer
     * with one of them as ingredient closes a cycle. One breadth-first walk with a visited set, so it is bounded.
     */
    private static Set<Integer> leadingBackTo(int output, Map<Integer, Set<Integer>> madeFrom) {
        Set<Integer> seen = new HashSet<>(Set.of(output));
        ArrayDeque<Integer> queue = new ArrayDeque<>(seen);
        while (!queue.isEmpty()) {
            for (int next : madeFrom.getOrDefault(queue.poll(), Set.of())) if (seen.add(next)) queue.add(next);
        }
        return seen;
    }

    /**
     * The one "basic" predicate. Variant C: in the material storage catalogue, the classified output itself, or made by
     * no Forge recipe that stays outside a cycle back to that output.
     */
    private static boolean isBasic(int itemId, int output, Set<Integer> storageItemIds, Map<Integer, List<Recipe>> producers,
                                   Set<Integer> cyclic) {
        return itemId == output || storageItemIds.contains(itemId)
                || producers.getOrDefault(itemId, List.of()).stream().allMatch(p -> closesCycle(p, cyclic));
    }

    private static boolean closesCycle(Recipe producer, Set<Integer> cyclic) {
        return producer.ingredients.stream().anyMatch(i -> cyclic.contains(i.itemId));
    }

    private static boolean hasBasicOnlyProducer(int itemId, int output, Set<Integer> storageItemIds,
                                                Map<Integer, List<Recipe>> producers, Set<Integer> cyclic) {
        return producers.get(itemId).stream().anyMatch(p -> !closesCycle(p, cyclic)
                && p.ingredients.stream().allMatch(i -> isBasic(i.itemId, output, storageItemIds, producers, cyclic)));
    }
}
