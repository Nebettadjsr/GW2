package craft;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAccumulator;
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
    private final LongAdder simsA = new LongAdder();
    private final LongAdder simsB = new LongAdder();
    private final LongAdder retries = new LongAdder();
    private final LongAdder nanosA = new LongAdder();
    private final LongAdder nanosB = new LongAdder();
    private final LongAdder skippable = new LongAdder();
    private final LongAdder violations = new LongAdder();
    private final LongAdder aWon = new LongAdder();
    private final LongAdder aGainSum = new LongAdder();
    private final LongAccumulator aGainMax = new LongAccumulator(Math::max, 0);
    private final LongAdder aFewerCrafts = new LongAdder();
    private final CandidateBSkip skipMode;
    /** The {@link #TOP_GAINS} recipes with the largest (a) gain, best first; guarded by itself. */
    private final List<GainEntry> topGains = new ArrayList<>();

    private static final int TOP_GAINS = 10;
    private static final Comparator<GainEntry> BEST_FIRST =
            Comparator.comparingLong(GainEntry::gain).reversed().thenComparingInt(GainEntry::recipeId);

    private record GainEntry(int recipeId, long gain) {
    }

    /** @param rowIds rows whose crafts may be captured; @param eligible decides on the finished row result */
    public PlanCapture(Set<Integer> rowIds, Predicate<CraftResult> eligible) {
        this(rowIds, eligible, CandidateBSkip.OFF);
    }

    /** As above, with the candidate (b) skip rule in {@code skipMode} (DOMAIN_SPEC.md section 22). */
    public PlanCapture(Set<Integer> rowIds, Predicate<CraftResult> eligible, CandidateBSkip skipMode) {
        this.rowIds = rowIds;
        this.eligible = eligible;
        this.skipMode = skipMode;
    }

    CandidateBSkip skipMode() {
        return skipMode;
    }

    /** The rule would skip (b) for this recipe; {@code ownedFirstChosen} is only known in shadow mode. */
    void skipDecided(boolean ownedFirstChosen) {
        skippable.increment();
        if (ownedFirstChosen) violations.increment();
    }

    /** Recipes where the skip rule held (shadow: would have skipped; on: skipped). */
    public long skippable() {
        return skippable.sum();
    }

    /** Shadow recipes where the rule would have skipped (b) but (b) was chosen: must stay 0. */
    public long skipViolations() {
        return violations.sum();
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

    /** Candidate (a) was selected and its total profit exceeds (b)'s by {@code gain} copper (positive). */
    void candidateAWon(int recipeId, long gain) {
        aWon.increment();
        aGainSum.add(gain);
        aGainMax.accumulate(gain);
        synchronized (topGains) {
            topGains.add(new GainEntry(recipeId, gain));
            topGains.sort(BEST_FIRST);
            if (topGains.size() > TOP_GAINS) topGains.remove(TOP_GAINS);
        }
    }

    /** The recipes with the largest (a) gain as {@code recipeId:gainCopper}, largest gain first, ties by recipe id. */
    public List<String> topGains() {
        synchronized (topGains) {
            return topGains.stream().map(e -> e.recipeId() + ":" + e.gain()).toList();
        }
    }

    /** The INFO line text for {@link #topGains}: {@code profit candA top=<id:gain>,<id:gain>,...}. */
    public static String topGainsLogLine(List<String> top) {
        return "profit candA top=" + String.join(",", top);
    }

    /** The selected plan reports fewer accepted crafts than candidate (b). */
    void selectedHasFewerCraftsThanB() {
        aFewerCrafts.increment();
    }

    /** One full-plan simulation of candidate (a) (per-craft) or (b) (owned-first) and its wall time on this thread. */
    void simulated(boolean ownedFirst, long nanos) {
        if (ownedFirst) {
            simsB.increment();
            nanosB.add(nanos);
        } else {
            simsA.increment();
            nanosA.add(nanos);
        }
    }

    /** One Max buy retry (cheapest-cash route) resolution of a craft. */
    void budgetRetried() {
        retries.increment();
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

    /** Simulation counts and summed candidate wall times of this pass (per-thread sums add up across threads). */
    public SimCounts simCounts() {
        return new SimCounts(simsA.sum(), simsB.sum(), retries.sum(), nanosA.sum(), nanosB.sum(),
                skippable.sum(), violations.sum(), aWon.sum(), aGainSum.sum(), aGainMax.get(), aFewerCrafts.sum(), topGains());
    }

    /**
     * Candidate (a)/(b) simulations, Max buy retry resolutions and the summed wall time (ns) of (a) and (b)
     * across recipes, plus the profit candidate (a) adds where it wins (copper) and the recipes whose selected plan
     * has fewer crafts than (b). Counts and durations only.
     */
    public record SimCounts(long simsA, long simsB, long retries, long nanosA, long nanosB,
                           long skippable, long violations,
                           long aWon, long aGainSum, long aGainMax, long aFewerCrafts, List<String> aTop) {
        public static final SimCounts NONE = new SimCounts(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, List.of());

        public long total() {
            return simsA + simsB + retries;
        }
    }
}
