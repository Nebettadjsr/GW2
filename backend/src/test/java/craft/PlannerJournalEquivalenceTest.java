package craft;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * STORY-PERF-425: candidate (b) runs on the journalled live state and {@code tryCraft} checks each character's stock
 * once. The full profit tables of generated data (own materials + buying, a roster with soulbound stock on several
 * characters, candidate (b) winners, WORK_LIMIT rows) must equal the tables the previous full-copy implementation
 * produced; the expected digests were recorded from that implementation.
 */
class PlannerJournalEquivalenceTest {

    private static final List<CharacterCraftingProfile> ROSTER = List.of(
            new CharacterCraftingProfile("A", Map.of("Artificer", 500, "Tailor", 500)),
            new CharacterCraftingProfile("B", Map.of("Artificer", 500, "Huntsman", 500)),
            new CharacterCraftingProfile("C", Map.of("Artificer", 400, "Tailor", 400, "Huntsman", 400)));

    private record Data(List<Recipe> recipes, Map<Integer, PriceQuote> tp, Map<Integer, Integer> owned,
                        Map<Integer, Integer> accountBound, Map<String, Map<Integer, Integer>> characterBound) { }

    private static Data generate(long seed, int raw, int recipeCount, int ownedPct) {
        Random rnd = new Random(seed);
        Map<Integer, PriceQuote> tp = new HashMap<>();
        Map<Integer, Integer> owned = new HashMap<>();
        Map<Integer, Integer> bound = new HashMap<>();
        Map<String, Map<Integer, Integer>> charBound = new HashMap<>();
        for (String c : new String[] {"A", "B", "C"}) charBound.put(c, new HashMap<>());
        String[] names = {"A", "B", "C"};
        List<Integer> pool = new ArrayList<>();
        for (int i = 1; i <= raw; i++) {
            int p = 5 + rnd.nextInt(300);
            tp.put(i, new PriceQuote(p, p + 2 + p / 10));
            int roll = rnd.nextInt(100);
            if (roll < ownedPct) owned.put(i, 1 + rnd.nextInt(40));
            else if (roll < ownedPct + 4) bound.put(i, 1 + rnd.nextInt(10));
            else if (roll < ownedPct + 20) charBound.get(names[rnd.nextInt(3)]).put(i, 1 + rnd.nextInt(10));
            pool.add(i);
        }
        String[] disc = {"Artificer", "Tailor", "Huntsman"};
        List<Recipe> recipes = new ArrayList<>();
        int inter = recipeCount * 4 / 10;
        for (int n = 0; n < recipeCount; n++) {
            boolean last = n >= inter;
            int out = last ? 100_000 + n : 1000 + n;
            List<Ingredient> ings = new ArrayList<>();
            Set<Integer> used = new HashSet<>();
            long cost = 0;
            int cnt = 2 + rnd.nextInt(3);
            for (int k = 0; k < cnt; k++) {
                int item = pool.get(rnd.nextInt(pool.size()));
                if (!used.add(item)) continue;
                int q = 1 + rnd.nextInt(5);
                ings.add(new Ingredient(item, q));
                cost += (long) tp.get(item).buyUnit * q;
            }
            int outputCount = rnd.nextInt(4) == 0 ? 1 + rnd.nextInt(3) : 1;
            recipes.add(new Recipe(n + 1, out, outputCount, 0, disc[rnd.nextInt(disc.length)], ings));
            int sell = (int) Math.max(10, cost * (60 + rnd.nextInt(90)) / 100 / outputCount);
            tp.put(out, new PriceQuote(Math.max(1, sell * 9 / 10), sell));
            if (!last) {
                pool.add(out);
                if (rnd.nextInt(100) < ownedPct / 2) owned.put(out, 1 + rnd.nextInt(10));
            }
        }
        return new Data(recipes, tp, owned, bound, charBound);
    }

    private static String describe(CraftResult r) {
        return r.craftableCount + "|" + r.profitCopper + "|" + r.totalProfitCopper + "|" + r.buyCostCopper + "|"
                + r.totalSellValueCopper + "|" + r.totalMatsSellValueCopper + "|" + new TreeMap<>(r.missingToBuy)
                + "|" + new TreeMap<>(r.missingToBuyOne) + "|" + new TreeMap<>(r.materialPurchaseCosts)
                + "|" + r.blockedReason + "|" + r.profitUnknown;
    }

    private record Table(long digest, int workLimited, long candidateBWon) { }

    private static Table table(int work) {
        long digest = 7;
        int limited = 0;
        long won = 0;
        for (long seed = 25_000; seed < 25_024; seed++) {
            Data d = generate(seed, 30, 80, new int[] {10, 30, 55}[(int) (seed % 3)]);
            CraftingSettings s = new CraftingSettings(true, true, seed % 2 == 0 ? 0 : 5_000, false, false,
                    seed % 4 == 0, false, Set.of(), Set.of(), Set.of()).withExpertMode(true);
            CraftingPlanner planner = new CraftingPlanner();
            if (work > 0) planner = planner.withWorkLimit(work);
            Set<Integer> allowed = new HashSet<>();
            d.recipes().forEach(r -> allowed.add(r.recipeId));
            PlanCapture capture = new PlanCapture(Set.of(), r -> false, CandidateBSkip.OFF);
            Map<Integer, CraftResult> results = planner.evaluateAllCoordinated(d.recipes(), d.owned(),
                    d.accountBound(), d.characterBound(), ROSTER, d.tp(), s, allowed, capture);
            won += capture.candidateBWon();
            for (var e : new TreeMap<>(results).entrySet()) {
                digest = digest * 31 + e.getKey();
                digest = digest * 31 + describe(e.getValue()).hashCode();
                if (e.getValue().blockedReason == BlockedReason.WORK_LIMIT) limited++;
            }
        }
        return new Table(digest, limited, won);
    }

    @Test
    void fullProfitTablesEqualThePreviousFullCopyImplementation() {
        Table plain = table(0);
        assertTrue(plain.candidateBWon() > 0, "some recipe is won by candidate (b)");
        assertEquals(EXPECTED_PLAIN, plain.digest());
    }

    @Test
    void workLimitedTablesEqualThePreviousFullCopyImplementation() {
        Table limited = table(40);
        assertTrue(limited.workLimited() > 0, "some recipe hits WORK_LIMIT");
        assertEquals(EXPECTED_LIMITED, limited.digest());
    }

    private static final long EXPECTED_PLAIN = 862900011201753073L;
    private static final long EXPECTED_LIMITED = -692574609514516402L;
}
