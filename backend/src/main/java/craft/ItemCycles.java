package craft;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The item-cycle rule shared by the step plan, the recipe tree and material readiness: an ingredient is not crafted
 * when its producer would, anywhere below, need an item that is already being produced above it on the path.
 */
final class ItemCycles {
    static final String REASON = "cycle: needs an item that is being produced above";

    private final Map<Integer, Recipe> producers;
    private final Map<Integer, Integer> outputByRecipe = new HashMap<>();

    /** @param producers the planner's producer per item; @param recipes every recipe that can appear on a path */
    ItemCycles(Map<Integer, Recipe> producers, Collection<Recipe> recipes) {
        this.producers = producers;
        for (Recipe r : recipes) outputByRecipe.put(r.recipeId, r.outputItemId);
    }

    /**
     * @param path   recipe ids being expanded above (empty: nothing is being produced above, never blocked)
     * @param target the project's recipe, whose output is on every non-empty path
     */
    boolean blocks(Recipe producer, Set<Integer> path, Recipe target) {
        if (path.isEmpty()) return false;
        Set<Integer> above = new HashSet<>();
        above.add(target.outputItemId);
        for (int recipeId : path) {
            Integer output = outputByRecipe.get(recipeId);
            if (output != null) above.add(output);
        }
        Set<Integer> seen = new HashSet<>();
        ArrayDeque<Recipe> queue = new ArrayDeque<>();
        queue.add(producer);
        seen.add(producer.recipeId);
        while (!queue.isEmpty()) {
            for (Ingredient i : queue.poll().ingredients) {
                if (above.contains(i.itemId)) return true;
                Recipe next = producers.get(i.itemId);
                if (next != null && !next.hasExpectedYield() && seen.add(next.recipeId)) queue.add(next);
            }
        }
        return false;
    }
}
