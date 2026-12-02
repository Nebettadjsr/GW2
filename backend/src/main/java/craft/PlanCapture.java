package craft;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Predicate;

/**
 * Per-request sink of one planning pass: the accepted crafts and the selected plan of the wanted rows (so the
 * order-book depth step does not simulate them again) and how often candidate (b) was compared and chosen
 * (DOMAIN_SPEC.md section 22). Counts only; no item ids or names. Crafts are kept only for rows that pass
 * {@code eligible}, so no memory is held for the other recipes.
 */
public final class PlanCapture {

    /** Captures nothing and counts nothing visible to anyone. */
    public static final PlanCapture NONE = new PlanCapture(Set.of(), r -> false);

    private final Set<Integer> rowIds;
    private final Predicate<CraftResult> eligible;
    private final Map<Integer, CraftingPlanner.AcceptedCrafts> captured = new ConcurrentHashMap<>();
    private final LongAdder evaluated = new LongAdder();
    private final LongAdder won = new LongAdder();

    /** @param rowIds rows whose crafts may be captured; @param eligible decides on the finished row result */
    public PlanCapture(Set<Integer> rowIds, Predicate<CraftResult> eligible) {
        this.rowIds = rowIds;
        this.eligible = eligible;
    }

    /** The simulator for one recipe: capturing only when this row may be wanted. */
    RecipeSimulator simulatorFor(int recipeId) {
        RecipeSimulator sim = rowIds.contains(recipeId)
                ? new RecipeSimulator(new CraftingResolver(), 0, true) : new RecipeSimulator();
        return this == NONE ? sim : sim.withCandidateCounts(this);
    }

    void candidatesCompared(boolean ownedFirstChosen) {
        evaluated.increment();
        if (ownedFirstChosen) won.increment();
    }

    void offer(int recipeId, CraftResult result, RecipeSimulationResult sim, boolean hypothetical) {
        if (hypothetical || !rowIds.contains(recipeId) || !eligible.test(result)) return;
        captured.put(recipeId, new CraftingPlanner.AcceptedCrafts(sim.getAcceptedCrafts(),
                sim.getReusedSeedAfterEachCraft(), sim.getRoute(), sim.getBlockedReason() == BlockedReason.WORK_LIMIT));
    }

    /** Rows captured from the planning pass, by recipe id. */
    public Map<Integer, CraftingPlanner.AcceptedCrafts> captured() {
        return captured;
    }

    /** Recipes for which both candidates were simulated and compared. */
    public long candidatesEvaluated() {
        return evaluated.sum();
    }

    /** Recipes where candidate (b) was selected over (a). */
    public long candidateBWon() {
        return won.sum();
    }
}
