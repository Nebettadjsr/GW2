package application;

import craft.CharacterCraftingProfile;
import craft.CraftResult;
import craft.CraftingGraph;
import craft.CraftingPlanner;
import craft.PlanCapture;
import craft.CraftingSettings;
import craft.Ingredient;
import parser.MysticForgeCatalogLoader;
import craft.Node;
import craft.PlannerContext;
import craft.PriceQuote;
import craft.Recipe;
import craft.RecipeTreeBuilder;
import craft.SingleCraftExplainer;
import craft.SingleCraftExplanation;
import model.AccountScope;
import repo.CharacterRepository;
import repo.CraftingGraphCache;
import repo.DiscChoice;
import repo.InventoryRepository;
import repo.ItemRepository;
import repo.RecipeRepository;
import repo.tp.TpPriceRepository;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Application-layer use case for the Crafting Profit flow: loads the
 * recipe/graph/roster/inventory/price/item data the documented flow needs and invokes the
 * coordinated planner and (lazily) the recipe-tree builder. Holds no JavaFX dependency and
 * reimplements no domain calculation; it only coordinates repositories and {@code craft.*} domain
 * calls on their behalf (STORY-APP-001).
 */
public class CraftingProfitService {

    private final RecipeRepository recipeRepo;
    private final InventoryRepository invRepo;
    private final TpPriceRepository tpRepo;
    private final ItemRepository itemRepo;
    private final CharacterRepository charRepo;
    private final CraftingGraphCache graphCache;
    private final CraftingPlanner planner;
    private final repo.WalletRepository walletRepo = new repo.WalletRepository();

    /**
     * The captured read view this service's operations load their inputs through.
     * When it carries a connection, every input read below runs on
     * it, so one operation cannot mix input generations or pair part-written refresh data with an
     * older completion marker. A {@link ProfitInputSession#detached(AccountScope)} session carries a scope but no
     * connection: the in-memory seam tests use to substitute scoped repository reads. Every connection-carrying
     * session is bound to one verified account, so pinned reads are always account-scoped.
     */
    private final ProfitInputSession session;

    /** Reads the stored order books of a set of items on the snapshot connection. */
    @FunctionalInterface
    public interface OrderBookSource {
        Map<Integer, domain.tp.OrderBook.Stored> load(Connection con, Set<Integer> itemIds) throws SQLException;
    }

    /** Null = no order-book depth (every row keeps its unit-quote result and reports NOT_NEEDED). */
    private OrderBookSource orderBooks;

    /** True when the last background retrieval of order books failed: a still-missing book is then UNAVAILABLE. */
    private boolean orderBookRetrievalFailed;

    private static final Logger LOG = LoggerFactory.getLogger(CraftingProfitService.class);
    private static final int LOG_EXAMPLES = 10;

    /** Rows made UNAVAILABLE by one depth pass, per reason, for the single diagnostic WARN line. */
    private static final class UnavailableTally {
        final List<String> captureMismatch = new ArrayList<>();
        final java.util.TreeSet<Integer> retrievalFailed = new java.util.TreeSet<>();
        final java.util.TreeSet<Integer> noListings = new java.util.TreeSet<>();
        final java.util.TreeSet<Integer> arithmetic = new java.util.TreeSet<>();
        int captureMismatchRows, retrievalFailedRows, noListingsRows, arithmeticRows;

        void log() {
            if (captureMismatchRows + retrievalFailedRows + noListingsRows + arithmeticRows == 0) return;
            LOG.warn("Order-book depth: rows UNAVAILABLE captureMismatch={} {} retrievalFailed={} missingItems={} "
                            + "noListings={} items={} arithmetic={} items={}",
                    captureMismatchRows, captureMismatch.stream().limit(LOG_EXAMPLES).toList(),
                    retrievalFailedRows, retrievalFailed.stream().limit(LOG_EXAMPLES).toList(),
                    noListingsRows, noListings.stream().limit(LOG_EXAMPLES).toList(),
                    arithmeticRows, arithmetic.stream().limit(LOG_EXAMPLES).toList());
        }
    }

    /** Reports that the order-book retrieval failed, so rows whose book is still missing are UNAVAILABLE, not LOADING. */
    public CraftingProfitService withOrderBookRetrievalFailed(boolean failed) {
        this.orderBookRetrievalFailed = failed;
        return this;
    }

    /** Prices eligible rows at order-book depth (DOMAIN_SPEC.md 20.1) with books read from this snapshot. */
    public CraftingProfitService withOrderBooks(OrderBookSource source) {
        this.orderBooks = source;
        return this;
    }

    /** Candidate (b) skip mode for the planning pass (DOMAIN_SPEC.md section 22); shadow unless configured. */
    public CraftingProfitService withCandidateBSkip(craft.CandidateBSkip mode) {
        this.candidateBSkip = mode;
        return this;
    }

    private craft.CandidateBSkip candidateBSkip = craft.CandidateBSkip.SHADOW;

    // Scoped to the most recent reload(); backs the lazy per-recipe tree lookup below so a stale
    // cache from an earlier reload() is never consulted (STORY-APP-001 acceptance criterion 3).
    private List<Recipe> lastAllRecipes = List.of();
    private CraftingSettings lastSettings;
    private Set<Integer> lastAllowedRecipeIds = Collections.emptySet();
    private Map<Integer, PriceQuote> lastTp = Map.of();
    private Map<Integer, CraftResult> lastResultsByRecipeId = Map.of();

    /**
     * Production wiring: request-local calculation state backed by the shared immutable graph
     * snapshot, reading every input through one captured account-scoped snapshot session.
     */
    public CraftingProfitService(CraftingGraphCache graphCache, ProfitInputSession session) {
        this(new RecipeRepository(), new InventoryRepository(), new TpPriceRepository(),
                new ItemRepository(), new CharacterRepository(), graphCache, new CraftingPlanner(),
                session);
    }

    /** The same seam, with the captured snapshot session the inputs are read through. */
    public CraftingProfitService(RecipeRepository recipeRepo,
                                 InventoryRepository invRepo,
                                 TpPriceRepository tpRepo,
                                 ItemRepository itemRepo,
                                 CharacterRepository charRepo,
                                 CraftingGraphCache graphCache,
                                 CraftingPlanner planner,
                                 ProfitInputSession session) {
        this.recipeRepo = recipeRepo;
        this.invRepo = invRepo;
        this.tpRepo = tpRepo;
        this.itemRepo = itemRepo;
        this.charRepo = charRepo;
        this.graphCache = graphCache;
        this.planner = planner;
        this.session = java.util.Objects.requireNonNull(session, "session");
    }

    /** Data loaded and computed for one reload() invocation, handed back to the presentation layer. */
    public record ProfitData(
            List<Recipe> visibleRecipes,
            List<Recipe> allRecipes,
            Map<Integer, CraftResult> resultsByRecipeId,
            Map<Integer, ItemRepository.ItemInfo> items,
            Map<Integer, PriceQuote> tp) {
    }

    private long lastLoadNanos;
    private long lastPlanNanos;
    private long lastDepthNanos;
    private int lastDepthEligible;
    private long lastCandidatesEvaluated;
    private long lastCandidateBWon;
    private PlanCapture.SimCounts lastSimCounts = PlanCapture.SimCounts.NONE;

    /** Stage durations of the most recent reload(): input loading, planning, depth (monotonic clock). */
    public StageTimes lastStageTimes() {
        return new StageTimes(lastLoadNanos, lastPlanNanos, lastDepthNanos, lastDepthEligible,
                lastCandidatesEvaluated, lastCandidateBWon, lastSimCounts);
    }

    /**
     * Durations in nanoseconds, the number of depth-eligible rows, and how many recipes had both candidates
     * (a)/(b) evaluated and how many of those chose (b); counts only, no identifying data.
     */
    public record StageTimes(long loadNanos, long planNanos, long depthNanos, int depthEligible,
                             long candidatesEvaluated, long candidateBWon, PlanCapture.SimCounts sims) {
        public static final StageTimes NONE = new StageTimes(0, 0, 0, 0, 0, 0, PlanCapture.SimCounts.NONE);
    }

    /** AC-OB-1: a row that is worth pricing at order-book depth. */
    private static boolean depthEligible(CraftResult r) {
        return r != null && r.craftableCount > 0 && !r.profitUnknown && (r.totalProfitCopper > 0 || r.profitCopper > 0);
    }

    /**
     * The finished planning stage of a calculation: candidates, loaded inputs, the unit-quote rows and the accepted
     * crafts kept for depth. Everything the order-book (depth) step needs besides the books themselves, so a
     * provisional answer's follow-up can price the rows at depth without planning again.
     */
    record Planned(Candidates candidates, CalculationInputs inputs, Map<Integer, CraftResult> unitResults,
                   Set<Integer> visibleIds, Map<Integer, CraftingPlanner.AcceptedCrafts> captured) { }

    private Planned lastPlanned;

    /** The planning stage of the most recent {@link #reload}, or null after {@link #reloadDepth}. */
    Planned lastPlanned() {
        return lastPlanned;
    }

    public ProfitData reload(DiscChoice choice, CraftingSettings settings) throws SQLException {
        settings = CraftingSettings.ordinaryOnly(settings);
        long t0 = System.nanoTime();
        Candidates candidates = loadCandidates(choice, settings);
        CalculationInputs inputs = loadCalculationInputs(choice, settings, candidates.allRecipes());
        long t1 = System.nanoTime();

        Set<Integer> visibleIds = candidates.visibleRecipes().stream().map(r -> r.recipeId).collect(Collectors.toSet());
        // Depth runs only with order books and a listing choice that allows it; then the planning pass keeps the
        // accepted crafts and selected plan of the eligible visible rows so depth does not simulate them again.
        boolean depthPossible = orderBooks != null && session.connection() != null
                && !(settings.listingBuy && settings.listingSell);
        PlanCapture capture = new PlanCapture(depthPossible ? visibleIds : Set.of(), CraftingProfitService::depthEligible,
                candidateBSkip);
        Map<Integer, CraftResult> resultsByRecipeId = planner.withVendorValues(inputs.vendorValues()).withWallet(inputs.wallet()).evaluateAllCoordinated(
                candidates.allRecipes(), inputs.sellableInventory(), inputs.accountBoundInventory(),
                inputs.characterBoundInventory(), inputs.roster(), inputs.tp(), settings,
                candidates.allowedRecipeIds(), capture);
        long t2 = System.nanoTime();
        this.lastCandidatesEvaluated = capture.candidatesEvaluated();
        this.lastCandidateBWon = capture.candidateBWon();
        this.lastSimCounts = capture.simCounts();
        Planned planned = new Planned(candidates, inputs, resultsByRecipeId, visibleIds, capture.captured());
        ProfitData data = priceAtDepth(planned, settings);
        long t3 = System.nanoTime();
        this.lastLoadNanos = t1 - t0;
        this.lastPlanNanos = t2 - t1;
        this.lastDepthNanos = t3 - t2;
        this.lastPlanned = planned;
        return data;
    }

    /**
     * Prices the rows of an earlier planning stage at depth of the books in this snapshot, without loading or
     * planning again. The rows equal those of {@link #reload} for the same inputs and books.
     */
    public ProfitData reloadDepth(Planned planned, CraftingSettings settings) throws SQLException {
        settings = CraftingSettings.ordinaryOnly(settings);
        long t0 = System.nanoTime();
        ProfitData data = priceAtDepth(planned, settings);
        this.lastLoadNanos = 0;
        this.lastPlanNanos = 0;
        this.lastDepthNanos = System.nanoTime() - t0;
        this.lastCandidatesEvaluated = 0;
        this.lastCandidateBWon = 0;
        this.lastSimCounts = PlanCapture.SimCounts.NONE;
        this.lastPlanned = null;
        return data;
    }

    private ProfitData priceAtDepth(Planned planned, CraftingSettings settings) throws SQLException {
        Candidates candidates = planned.candidates();
        CalculationInputs inputs = planned.inputs();
        Map<Integer, CraftResult> resultsByRecipeId = applyDepth(candidates, inputs, settings,
                planned.unitResults(), planned.visibleIds(), planned.captured());
        this.lastAllRecipes = candidates.allRecipes();
        this.lastSettings = settings;
        this.lastAllowedRecipeIds = candidates.allowedRecipeIds();
        this.lastTp = inputs.tp();
        markStockSales(candidates, inputs, settings, resultsByRecipeId);
        this.lastResultsByRecipeId = resultsByRecipeId;
        return new ProfitData(candidates.visibleRecipes(), candidates.allRecipes(),
                resultsByRecipeId, inputs.items(), inputs.tp());
    }

    /**
     * Sets {@link CraftResult#includesStockSale} on the visible rows. Only Expert mode runs the check, and only for a
     * row whose selected plan is the per-craft one (the plan that can leave owned materials unused); it is the same
     * check the detail uses, for the row's reported (depth-planned) count.
     */
    private void markStockSales(Candidates candidates, CalculationInputs inputs, CraftingSettings settings,
                                Map<Integer, CraftResult> results) {
        if (!settings.expertMode) return;
        candidates.visibleRecipes().parallelStream().forEach(recipe -> {
            CraftResult row = results.get(recipe.recipeId);
            if (row == null || row.route != craft.SimulationRoute.PER_CRAFT || row.craftableCount <= 0) return;
            row.includesStockSale = !new SingleCraftExplainer(inputs.vendorValues()).withWallet(inputs.wallet())
                    .sellFromStock(recipe, candidates.allRecipes(), inputs.sellableInventory(),
                            inputs.accountBoundInventory(), inputs.characterBoundInventory(), inputs.roster(),
                            inputs.tp(), settings, candidates.allowedRecipeIds(), row.craftableCount)
                    .items().isEmpty();
        });
    }

    /**
     * Freshly calculated detail for one selected recipe:
     * loads this operation's own inputs, checks {@code recipeId} against the candidate set those
     * inputs just produced, and derives both the row summary and the semantic explanation from
     * them. This is a fresh calculation, not retrieval of an earlier reload()'s result.
     *
     * <p>Nothing here reads or writes the {@code last*} fields above, and every mutable planning
     * state belongs to one {@link CraftingPlanner}/{@link SingleCraftExplainer} call, so
     * successive or concurrent invocations with different scopes and settings cannot contaminate
     * one another and a failure leaves nothing behind. The explanation starts from the same
     * captured initial inventory the row's simulation started from, never from what that
     * simulation had left, and no price, inventory, item or graph read happens while it is built.
     */
    public CraftingResolutionDetail resolveDetail(int recipeId, DiscChoice choice, CraftingSettings settings)
            throws SQLException {
        settings = CraftingSettings.ordinaryOnly(settings);
        Candidates candidates = loadCandidates(choice, settings);

        Recipe selected = candidates.selected(recipeId);
        if (selected == null) {
            return CraftingResolutionDetail.recipeNotInCalculation(recipeId);
        }

        CalculationInputs inputs = loadCalculationInputs(choice, settings, candidates.allRecipes());

        CraftResult row = planner.withVendorValues(inputs.vendorValues()).withWallet(inputs.wallet()).evaluateOneCoordinated(
                selected, candidates.allRecipes(), inputs.sellableInventory(),
                inputs.accountBoundInventory(), inputs.characterBoundInventory(), inputs.roster(),
                inputs.tp(), settings, candidates.allowedRecipeIds());
        Map<Integer, CraftResult> priced = applyDepth(candidates, inputs, settings,
                Map.of(recipeId, row), Set.of(recipeId), Map.of());
        row = priced.get(recipeId);

        // A depth plan of zero crafts (first craft beyond the market or budget) explains zero crafts: no tree, no
        // output; the stop reason is in the row's order-book block. Replaying a craft at unit quotes would contradict it.
        boolean zeroDepthPlan = row.orderBook != null
                && row.orderBook.state() == craft.OrderBookResult.State.APPLIED && row.craftableCount == 0;
        SingleCraftExplanation explanation = zeroDepthPlan
                ? new SingleCraftExplanation(recipeId, selected.outputItemId, 0, true, null)
                : new SingleCraftExplainer(inputs.vendorValues()).withWallet(inputs.wallet()).explainCoordinatedResult(
                selected, candidates.allRecipes(), inputs.sellableInventory(),
                inputs.accountBoundInventory(), inputs.characterBoundInventory(), inputs.roster(),
                inputs.tp(), settings, candidates.allowedRecipeIds(), row.craftableCount);

        craft.StockSale sellFromStock = zeroDepthPlan ? craft.StockSale.NONE
                : new SingleCraftExplainer(inputs.vendorValues()).withWallet(inputs.wallet()).sellFromStock(
                selected, candidates.allRecipes(), inputs.sellableInventory(),
                inputs.accountBoundInventory(), inputs.characterBoundInventory(), inputs.roster(),
                inputs.tp(), settings, candidates.allowedRecipeIds(), row.craftableCount);

        row.includesStockSale = settings.expertMode && !sellFromStock.items().isEmpty();
        return CraftingResolutionDetail.of(
                recipeId, selected, row, explanation, inputs.items(), inputs.tp(), sellFromStock);
    }

    /**
     * AC-OB-1 to AC-OB-10: re-simulates the eligible rows among {@code rowIds} with captured accepted crafts and
     * prices them at the depth of the order books read from this snapshot. Rows outside AC-OB-1 keep their result
     * (NOT_NEEDED); a row whose book is missing keeps the unit quotes (LOADING), as does one that cannot be priced
     * (UNAVAILABLE). The explanation of a row later uses the reported (planned) count.
     */
    private Map<Integer, CraftResult> applyDepth(Candidates candidates, CalculationInputs inputs,
                                                 CraftingSettings settings, Map<Integer, CraftResult> results,
                                                 Set<Integer> rowIds,
                                                 Map<Integer, CraftingPlanner.AcceptedCrafts> planned)
            throws SQLException {
        Connection con = session.connection();
        if (orderBooks == null || con == null || (settings.listingBuy && settings.listingSell)) return results;
        Set<Integer> eligible = new HashSet<>();
        for (Integer id : rowIds) {
            if (depthEligible(results.get(id))) eligible.add(id);
        }
        lastDepthEligible = eligible.size();
        if (eligible.isEmpty()) return results;

        CraftingPlanner depthPlanner = planner.withVendorValues(inputs.vendorValues())
                .withWallet(inputs.wallet());
        // Rows the planning pass already captured are not simulated again; only the others (a single-row detail
        // calculation, a row whose capture was not kept) are captured by one extra simulation.
        Map<Integer, CraftingPlanner.AcceptedCrafts> captured = new HashMap<>();
        Set<Integer> uncaptured = new HashSet<>();
        for (Integer id : eligible) {
            CraftingPlanner.AcceptedCrafts known = planned.get(id);
            if (known != null) captured.put(id, known); else uncaptured.add(id);
        }
        if (!uncaptured.isEmpty()) {
            captured.putAll(depthPlanner.captureAcceptedCoordinated(
                    candidates.allRecipes(), inputs.sellableInventory(), inputs.accountBoundInventory(),
                    inputs.characterBoundInventory(), inputs.roster(), inputs.tp(), settings,
                    candidates.allowedRecipeIds(), uncaptured));
        }
        Map<Integer, Recipe> recipes = new HashMap<>();
        for (Recipe r : candidates.allRecipes()) if (eligible.contains(r.recipeId)) recipes.put(r.recipeId, r);

        Map<Integer, Set<Integer>> needed = new HashMap<>();
        Set<Integer> allNeeded = new HashSet<>();
        for (Integer id : eligible) {
            CraftingPlanner.AcceptedCrafts crafts = captured.get(id);
            Recipe recipe = recipes.get(id);
            if (crafts == null || recipe == null) continue;
            Set<Integer> ids = craft.OrderBookDepthPlanner.neededItemIds(recipe, crafts.crafts(), settings);
            needed.put(id, ids);
            allNeeded.addAll(ids);
        }
        Map<Integer, domain.tp.OrderBook.Stored> stored = orderBooks.load(con, allNeeded);

        Map<Integer, CraftResult> out = new HashMap<>(results);
        UnavailableTally tally = new UnavailableTally();
        PlannerContext depthContext = null;
        for (Integer id : eligible) {
            CraftResult unit = results.get(id);
            Set<Integer> ids = needed.get(id);
            CraftingPlanner.AcceptedCrafts crafts = captured.get(id);
            if (ids == null || crafts == null || crafts.crafts().size() != unit.craftableCount) {
                tally.captureMismatchRows++;
                tally.captureMismatch.add("recipe " + id + " captured "
                        + (crafts == null ? "none" : String.valueOf(crafts.crafts().size()))
                        + " vs craftable " + unit.craftableCount);
                out.put(id, unit.withOrderBook(craft.OrderBookResult.unavailable(Set.of())));
                continue;
            }
            String version = booksVersion(ids, stored);
            Map<Integer, craft.OrderBook> books = new HashMap<>();
            boolean loading = false;
            boolean unavailable = false;
            java.util.TreeSet<Integer> missingItems = new java.util.TreeSet<>();
            java.util.TreeSet<Integer> emptyItems = new java.util.TreeSet<>();
            for (Integer item : ids) {
                domain.tp.OrderBook.Stored s = stored.get(item);
                if (s == null) { loading = true; missingItems.add(item); continue; }
                if (s.book().noListings()) { unavailable = true; emptyItems.add(item); }
                books.put(item, toDomainBook(s.book()));
            }
            if (loading || unavailable) {
                // An empty book makes the row unavailable at once (AC-OB-10); a missing book only keeps it
                // loading until retrieval has failed.
                boolean missingBookFailed = loading && orderBookRetrievalFailed;
                craft.OrderBookResult.State state = unavailable || missingBookFailed
                        ? craft.OrderBookResult.State.UNAVAILABLE : craft.OrderBookResult.State.LOADING;
                out.put(id, unit.withOrderBook(new craft.OrderBookResult(state, null, ids, version)));
                if (state == craft.OrderBookResult.State.UNAVAILABLE) {
                    if (!emptyItems.isEmpty()) {
                        tally.noListingsRows++;
                        tally.noListings.addAll(emptyItems);
                    }
                    if (missingBookFailed) {
                        tally.retrievalFailedRows++;
                        tally.retrievalFailed.addAll(missingItems);
                    }
                }
                continue;
            }
            try {
                craft.DepthPlan plan = craft.OrderBookDepthPlanner.plan(recipes.get(id), crafts.crafts(),
                        crafts.reusedSeedAfterCraft(), books, inputs.tp(), settings, unit);
                if (depthContext == null && plan.plannedCount() != 0) {
                    depthContext = depthPlanner.coordinatedContext(candidates.allRecipes(), inputs.tp(), settings,
                            candidates.allowedRecipeIds(), inputs.roster());
                }
                CraftResult base = plan.plannedCount() == 0 ? unit : depthPlanner.evaluateLimitedCoordinated(
                        recipes.get(id), depthContext, inputs.sellableInventory(),
                        inputs.accountBoundInventory(), inputs.characterBoundInventory(), plan.plannedCount(), crafts);
                CraftResult depth = CraftResult.atDepth(base, plan, ids);
                depth.orderBook = depth.orderBook.withBooksVersion(version);
                out.put(id, depth);
            } catch (ArithmeticException outOfRange) {
                tally.arithmeticRows++;
                tally.arithmetic.addAll(ids);
                out.put(id, unit.withOrderBook(craft.OrderBookResult.unavailable(ids).withBooksVersion(version)));
            }
        }
        tally.log();
        return out;
    }

    /**
     * Digest of the versions of exactly the books {@code ids} name, as read in this snapshot: a missing book and a
     * stored one (identified by its observation time and content) differ, so a book arriving or changing changes it.
     */
    private static String booksVersion(Set<Integer> ids, Map<Integer, domain.tp.OrderBook.Stored> stored) {
        if (ids.isEmpty()) return "";
        StringBuilder material = new StringBuilder();
        for (Integer item : new java.util.TreeSet<>(ids)) {
            domain.tp.OrderBook.Stored s = stored.get(item);
            material.append(item).append('=');
            if (s == null) material.append("missing");
            else material.append(s.fetchedAt()).append('#').append(s.book());
            material.append(';');
        }
        try {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(material.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(32);
            for (int i = 0; i < 16; i++) hex.append(String.format("%02x", hash[i]));
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", impossible);
        }
    }

    private static craft.OrderBook toDomainBook(domain.tp.OrderBook book) {
        List<craft.OrderBook.Level> sell = new ArrayList<>();
        for (int i = 0; i < book.sellPrices().size(); i++) {
            sell.add(new craft.OrderBook.Level(book.sellPrices().get(i), book.sellCumulative().get(i)));
        }
        List<craft.OrderBook.Level> buy = new ArrayList<>();
        for (int i = 0; i < book.buyPrices().size(); i++) {
            buy.add(new craft.OrderBook.Level(book.buyPrices().get(i), book.buyCumulative().get(i)));
        }
        return new craft.OrderBook(sell, buy);
    }

    /**
     * The recipes this operation may show and resolve through. Request-local: an instance belongs
     * to the one reload()/resolveDetail() call that loaded it.
     */
    record Candidates(List<Recipe> visibleRecipes,
                              List<Recipe> allRecipes,
                              Set<Integer> allowedRecipeIds) {

        /**
         * The graph recipe this operation would produce a row for, or null when it would produce
         * none - either because the recipe is outside the visible set, or because the visible set
         * named a recipe the crafting graph does not contain, for which the table has no row
         * either.
         */
        Recipe selected(int recipeId) {
            if (!allowedRecipeIds.contains(recipeId)) return null;
            for (Recipe r : allRecipes) {
                if (r.recipeId == recipeId) return r;
            }
            return null;
        }
    }

    /** One selected Forge project; requestedTarget is desired output, while batchTarget marks a random root plan. */
    public record ForgeProjectData(craft.ForgeProjectPlanner.Project project, boolean referenceOnly, boolean batchTarget,
                                   long requestedTarget, Map<Integer, ItemRepository.ItemInfo> items,
                                   Map<Integer, PriceQuote> tp, boolean walletKnown,
                                   Map<Integer, List<String>> ownedLocations,
                                   craft.ForgeProjectPlanner.RecipePart recipeTree,
                                   craft.ForgeMaterialProgress.Progress materialProgress,
                                   List<Ingredient> baseIngredients, boolean unknownQuantity, String meanSource,
                                   String wikiUrl, List<Integer> possibleOutputs) {
        public ForgeProjectData(craft.ForgeProjectPlanner.Project project, boolean referenceOnly, boolean batchTarget,
                                long requestedTarget, Map<Integer, ItemRepository.ItemInfo> items,
                                Map<Integer, PriceQuote> tp, boolean walletKnown, Map<Integer, List<String>> ownedLocations,
                                craft.ForgeProjectPlanner.RecipePart recipeTree,
                                craft.ForgeMaterialProgress.Progress materialProgress, List<Ingredient> baseIngredients,
                                boolean unknownQuantity, String meanSource, String wikiUrl) {
            this(project, referenceOnly, batchTarget, requestedTarget, items, tp, walletKnown, ownedLocations, recipeTree,
                    materialProgress, baseIngredients, unknownQuantity, meanSource, wikiUrl, List.of());
        }

        public ForgeProjectData(craft.ForgeProjectPlanner.Project project, boolean referenceOnly, boolean batchTarget,
                                long requestedTarget, Map<Integer, ItemRepository.ItemInfo> items,
                                Map<Integer, PriceQuote> tp, boolean walletKnown, Map<Integer, List<String>> ownedLocations,
                                craft.ForgeProjectPlanner.RecipePart recipeTree,
                                craft.ForgeMaterialProgress.Progress materialProgress, List<Ingredient> baseIngredients) {
            this(project, referenceOnly, batchTarget, requestedTarget, items, tp, walletKnown, ownedLocations, recipeTree,
                    materialProgress, baseIngredients, false, null, null);
        }

        public ForgeProjectData(craft.ForgeProjectPlanner.Project project, boolean referenceOnly, boolean batchTarget,
                                long requestedTarget, Map<Integer, ItemRepository.ItemInfo> items,
                                Map<Integer, PriceQuote> tp, boolean walletKnown) {
            this(project, referenceOnly, batchTarget, requestedTarget, items, tp, walletKnown, Map.of(), null, null, List.of());
        }
    }

    /**
     * Exact planning of ONE Mystic Forge target (no profit simulation, no budget, no per-root loop). Shared stock is the
     * account Materials/Bank pool plus account-bound and Bank-resident soulbound stock (Forge Bank exception); carried
     * character-bound stock is not pooled across owners. Returns null when {@code recipeId} is not a known Forge recipe.
     */
    /**
     * The explicit quote ids this project's public path needs (null when the recipe is unknown): structure only, so
     * no calculation or price is needed to discover them.
     */
    public Set<Integer> forgeProjectItemIds(int recipeId) throws SQLException {
        craft.ForgeReferenceRecipes.Reference ref = craft.ForgeReferenceRecipes.byId(recipeId);
        Recipe root = ref != null ? ref.asPlanningTarget()
                : MysticForgeCatalogLoader.bundled().recipes().stream().filter(r -> r.recipeId == recipeId).findFirst().orElse(null);
        if (root == null) return null;
        return forgePlanner(forgeProducers()).pathItemIds(root);
    }

    /**
     * Every quote id this project's calculation reads: its public path plus, when own-stock valuation is on, the
     * ordinary valuation closure beneath the owned path items (all alternative producers). One dependency definition
     * shared with {@link #planForgeProject}'s valuer, read from the same session snapshot.
     */
    public Set<Integer> forgeProjectPriceIds(int recipeId, craft.ForgeSettings settings) throws SQLException {
        Set<Integer> path = forgeProjectItemIds(recipeId);
        if (path == null || !settings.valueOwn()) return path;
        InventoryRepository.CoordinatedInventory inv =
                invRepo.loadOwnedInventoryForCharacters(session.connection(), session.scope(), Set.of(), true);
        Set<Integer> all = new java.util.TreeSet<>(path);
        all.addAll(ownedValuationClosure(forgeProducers(), withCategoryMatches(session.connection(), recipeId, path, inv), inv));
        return all;
    }

    /**
     * The union of the quote ids of several projects' public paths, from one planner. Own-stock valuation is not
     * supported here (the tile sign never values own stock), so the settings must have {@code valueOwn} off.
     */
    public Set<Integer> forgeProjectPriceIds(Collection<Integer> recipeIds, craft.ForgeSettings settings) throws SQLException {
        if (settings.valueOwn()) throw new IllegalArgumentException("own-stock valuation is not supported for several projects");
        craft.ForgeProjectPlanner planner = forgePlanner(forgeProducers());
        Set<Integer> all = new java.util.TreeSet<>();
        for (int id : recipeIds) {
            Recipe root = forgeRoot(id);
            if (root != null) all.addAll(planner.pathItemIds(root));
        }
        return all;
    }

    private List<Recipe> forgeProducers() throws SQLException {
        List<Recipe> producers = new ArrayList<>();
        try {
            producers.addAll(graphCache.loadForSnapshot(session.connection()).getRecipes());
        } catch (Exception e) {
            throw new RuntimeException("Failed to load crafting graph cache", e);
        }
        producers.addAll(MysticForgeCatalogLoader.bundled().recipes());
        producers.addAll(craft.VendorAcquisitions.forgeProjectRecipes());
        producers.addAll(catalogVendorOffers().values().stream().map(craft.CatalogVendors.Offer::recipe).toList());
        return producers;
    }

    /**
     * Catalogue coin vendors for items that cannot be traded (account bound); a tradeable item stays a Trading Post
     * leaf, so the Trading Post wins by construction. An item row that is missing adds no producer.
     */
    private Map<Integer, craft.CatalogVendors.Offer> catalogVendorOffers() throws SQLException {
        Map<Integer, craft.CatalogVendors.Offer> candidates = craft.CatalogVendors.offers(MysticForgeCatalogLoader.bundled());
        Map<Integer, ItemRepository.ItemInfo> info = itemRepo.loadItems(session.connection(), candidates.keySet());
        candidates.keySet().removeIf(id -> info.get(id) == null || !Boolean.TRUE.equals(info.get(id).accountBound));
        return candidates;
    }

    private craft.ForgeProjectPlanner forgePlanner(List<Recipe> producers) throws SQLException {
        Map<Integer, String> texts = new java.util.HashMap<>();
        catalogVendorOffers().forEach((id, offer) -> texts.put(id, offer.merchantText()));
        return new craft.ForgeProjectPlanner(producers, texts);
    }

    public ForgeProjectData planForgeProject(int recipeId, long target) throws SQLException {
        return planForgeProject(recipeId, target, craft.ForgeSettings.DEFAULT);
    }

    public ForgeProjectData planForgeProject(int recipeId, long target, craft.ForgeSettings settings) throws SQLException {
        Recipe root = forgeRoot(recipeId);
        if (root == null) return null;
        ForgeShared shared = forgeShared(session.connection(), !root.categories.isEmpty());
        // Quotes for exactly this project's public path (the same ids its source identity/admission cover).
        Map<Integer, PriceQuote> tp = tpRepo.loadCurrentTradeableQuotes(shared.con(), shared.planner().pathItemIds(root));
        return planForgeRoot(shared, root, recipeId, target, settings, tp, true);
    }

    /**
     * The projects of several roots (the paths of one tile) planned in turn over one load of the producers, planner,
     * quotes, inventory and wallet. Each result carries the plan only (no item rows, locations or material tree), enough
     * for the economics. An id that is not a known Forge recipe is absent from the result.
     */
    public Map<Integer, ForgeProjectData> planForgeProjects(Collection<Integer> recipeIds, long target,
                                                            craft.ForgeSettings settings) throws SQLException {
        Map<Integer, Recipe> roots = new java.util.LinkedHashMap<>();
        for (int id : recipeIds) {
            Recipe root = forgeRoot(id);
            if (root != null) roots.put(id, root);
        }
        Map<Integer, ForgeProjectData> result = new java.util.LinkedHashMap<>();
        if (roots.isEmpty()) return result;
        ForgeShared shared = forgeShared(session.connection(), roots.values().stream().anyMatch(r -> !r.categories.isEmpty()));
        Set<Integer> union = new HashSet<>();
        roots.values().forEach(root -> union.addAll(shared.planner().pathItemIds(root)));
        Map<Integer, PriceQuote> tp = tpRepo.loadCurrentTradeableQuotes(shared.con(), union);
        for (var root : roots.entrySet()) {
            result.put(root.getKey(), planForgeRoot(shared, root.getValue(), root.getKey(), target, settings, tp, false));
        }
        return result;
    }

    private static Recipe forgeRoot(int recipeId) {
        craft.ForgeReferenceRecipes.Reference ref = craft.ForgeReferenceRecipes.byId(recipeId);
        return ref != null ? ref.asPlanningTarget()
                : MysticForgeCatalogLoader.bundled().recipes().stream().filter(r -> r.recipeId == recipeId).findFirst().orElse(null);
    }

    /** What every project of one session shares: producers, planner, stock, known recipes and wallet. */
    private record ForgeShared(Connection con, List<Recipe> producers, craft.ForgeProjectPlanner planner,
                               InventoryRepository.CoordinatedInventory inv, craft.ForgeProjectPlanner.Inventory inventory,
                               List<CharacterCraftingProfile> roster, Set<Integer> knownRecipeIds, Set<Integer> autoLearned,
                               Set<Integer> learnedFromItem, Map<Integer, Long> wallet,
                               Map<Integer, craft.CategoryRules.ItemFacts> ownedFacts) { }

    /** {@code needFacts}: some root has category ingredients, so the owned items' metadata is read once. */
    private ForgeShared forgeShared(Connection con, boolean needFacts) throws SQLException {
        List<Recipe> producers = forgeProducers();
        // Clover references are never producers: they are deliberately not in this list.
        craft.ForgeProjectPlanner planner = forgePlanner(producers);
        // Binding pools stay separate (sellable / account-bound / per-owner carried and Bank namespaces): the planner
        // applies the shared PlanState rules, so a Forge step may use any owner's Bank stock and an ordinary step only
        // its assigned eligible character's own stock. Nothing is collapsed into one shared map here.
        InventoryRepository.CoordinatedInventory inv = invRepo.loadOwnedInventoryForCharacters(con, session.scope(), Set.of(), true);
        craft.ForgeProjectPlanner.Inventory inventory = new craft.ForgeProjectPlanner.Inventory(
                inv.sellable(), inv.accountBound(), inv.characterBound());
        Map<Integer, Long> wallet = null;
        if (session.walletAuthorized()) {
            Map<Integer, Integer> w = walletRepo.load(con, session.scope(), session.walletEvaluatedAt(), session.walletMaxAge()).orElse(null);
            if (w != null) { wallet = new HashMap<>(); for (var e : w.entrySet()) wallet.put(e.getKey(), (long) e.getValue()); }
        }
        return new ForgeShared(con, producers, planner, inv, inventory, buildCoordinatedRoster(null),
                recipeRepo.loadKnownRecipeIds(con, session.scope()), recipeRepo.loadRecipeIdsWithFlag(con, "AutoLearned"),
                recipeRepo.loadRecipeIdsWithFlag(con, "LearnedFromItem"), wallet, needFacts ? ownedItemFacts(con, inv) : Map.of());
    }

    /** {@code full} adds the material tree, item rows and stock locations the project page shows. */
    private ForgeProjectData planForgeRoot(ForgeShared shared, Recipe root, int recipeId, long target,
                                           craft.ForgeSettings settings, Map<Integer, PriceQuote> tp, boolean full) throws SQLException {
        craft.ForgeReferenceRecipes.Reference ref = craft.ForgeReferenceRecipes.byId(recipeId);
        Connection con = shared.con();
        craft.ForgeProjectPlanner planner = shared.planner();
        InventoryRepository.CoordinatedInventory inv = shared.inv();
        craft.ForgeProjectPlanner.Inventory inventory = shared.inventory();
        Set<Integer> pathIds = planner.pathItemIds(root);
        craft.OwnedValuer valuer = null;
        if (settings.valueOwn()) valuer = forgeOwnedValuer(con, shared.producers(), withCategoryMatches(root, con, pathIds, inv), inv);
        craft.ForgeProjectPlanner.Context context = new craft.ForgeProjectPlanner.Context(
                shared.roster(), shared.knownRecipeIds(), valuer,
                root.categories.isEmpty() ? Map.of() : shared.ownedFacts(),
                shared.autoLearned(), shared.learnedFromItem());
        Map<Integer, Long> wallet = shared.wallet();

        boolean unknownQuantity = root.unknownQuantity;
        boolean randomItem = root.isRandomItem();
        boolean batchTarget = ref != null || root.hasExpectedYield() || unknownQuantity || randomItem;
        long planQuantity = ref != null ? ref.estimatedBatchesForOutput(target)
                : root.hasExpectedYield() ? root.expectedYield.estimatedBatchesForOutput(target, root.selfSeedUnits()) : target;
        craft.ForgeProjectPlanner.Project project = planner.plan(root, planQuantity, batchTarget, inventory, context, wallet, tp, settings);
        String meanSource = root.hasExpectedYield() ? root.expectedYield.meanSource().name() : null;
        if (!full) {
            return new ForgeProjectData(project, ref != null || unknownQuantity || randomItem, batchTarget, target, Map.of(), tp,
                    wallet != null, Map.of(), null, null, root.ingredients, unknownQuantity, meanSource, null, root.possibleOutputs);
        }
        // Every project carries a material list; a batch target's is sized to its planned batch count.
        craft.ForgeProjectPlanner.RecipePart recipeTree = batchTarget
                ? planner.batchRecipeTree(root, planQuantity, project.tree().needed(), inventory, context, wallet, settings.useOwn(), settings.daily())
                : planner.recipeTree(root, target, inventory, context, wallet, settings.useOwn(), settings.reduce(), settings.daily());
        craft.ForgeMaterialProgress.Progress materialProgress = !settings.useOwn() ? null
                : batchTarget ? planner.batchMaterialProgress(root, inventory, context, wallet, project)
                : planner.materialProgress(root, target, inventory, context, wallet, project);
        Set<Integer> shown = new HashSet<>();
        if (recipeTree != null) collectRecipeItems(recipeTree, shown);
        shown.add(root.outputItemId);
        shown.addAll(root.possibleOutputs);
        for (Ingredient i : root.ingredients) shown.add(i.itemId);
        project.items().forEach(l -> shown.add(l.itemId()));
        project.steps().forEach(st -> shown.add(st.outputItemId()));
        if (project.notes() != null) {
            for (var v : project.notes().estimate().variants()) {
                shown.add(v.outputItemId());
                v.ingredients().forEach(l -> shown.add(l.itemId()));
            }
        }
        Map<Integer, ItemRepository.ItemInfo> items = ForgeCatalogItems.infos(MysticForgeCatalogLoader.bundled(), shown,
                ids -> itemRepo.loadItems(con, ids));
        Set<Integer> ownedIds = project.items().stream().filter(l -> l.fromOwned() > 0)
                .map(craft.ForgeProjectPlanner.ItemLine::itemId).collect(Collectors.toSet());
        Map<Integer, List<String>> locations = invRepo.loadItemLocations(con, session.scope(), ownedIds);
        craft.MysticForgeCatalog.Provenance provenance = MysticForgeCatalogLoader.bundled().provenance(recipeId);
        String wikiUrl = ref != null ? ref.wikiUrl() : provenance == null ? null
                : provenance.wikiUrl();
        return new ForgeProjectData(project, ref != null || unknownQuantity || randomItem, batchTarget, target, items, tp,
                wallet != null, locations, recipeTree, materialProgress, root.ingredients, unknownQuantity, meanSource,
                wikiUrl, root.possibleOutputs);
    }

    /** The path ids plus the owned items the root's category ingredients can consume, so they are valued and quoted too. */
    private Set<Integer> withCategoryMatches(Recipe root, Connection con, Set<Integer> pathIds,
                                             InventoryRepository.CoordinatedInventory inv) throws SQLException {
        if (root.categories.isEmpty()) return pathIds;
        Set<Integer> all = new HashSet<>(pathIds);
        for (craft.CategoryRequirement c : root.categories) {
            all.addAll(craft.CategoryRules.candidates(c, ownedItemFacts(con, inv).values(), root));
        }
        return all;
    }

    private Set<Integer> withCategoryMatches(Connection con, int recipeId, Set<Integer> pathIds,
                                             InventoryRepository.CoordinatedInventory inv) throws SQLException {
        craft.ForgeReferenceRecipes.Reference ref = craft.ForgeReferenceRecipes.byId(recipeId);
        Recipe root = ref != null ? ref.asPlanningTarget()
                : MysticForgeCatalogLoader.bundled().recipes().stream().filter(r -> r.recipeId == recipeId).findFirst().orElse(null);
        return withCategoryMatches(root, con, pathIds, inv);
    }

    /** Cached metadata of every owned item, for matching category ingredients such as "Ascended scepter". */
    private Map<Integer, craft.CategoryRules.ItemFacts> ownedItemFacts(Connection con,
                                                                         InventoryRepository.CoordinatedInventory inv) throws SQLException {
        Set<Integer> owned = new HashSet<>(inv.sellable().keySet());
        owned.addAll(inv.accountBound().keySet());
        inv.characterBound().values().forEach(m -> owned.addAll(m.keySet()));
        Map<Integer, craft.CategoryRules.ItemFacts> facts = new HashMap<>();
        itemRepo.loadItems(con, owned).forEach((id, i) -> facts.put(id,
                new craft.CategoryRules.ItemFacts(id, i.name, i.type, i.subtype, i.rarity, i.vendorValue)));
        return facts;
    }

    private static void collectRecipeItems(craft.ForgeProjectPlanner.RecipePart part, Set<Integer> ids) {
        ids.add(part.itemId());
        part.children().forEach(child -> collectRecipeItems(child, ids));
    }

    /**
     * Owned-stock valuation for one Forge project through the ordinary section 11/11.2 rules (instant-sell side, instant-buy
     * crafting inputs, vendor sell fallback), independent of the project's acquisition price mode. Reads the same
     * session snapshot: owned path items plus the ordinary crafting subgraph beneath them.
     */
    private craft.OwnedValuer forgeOwnedValuer(Connection con, List<Recipe> producers, Set<Integer> pathIds,
                                               InventoryRepository.CoordinatedInventory inv) throws SQLException {
        Map<Integer, List<Recipe>> byOutput = valuationProducers(producers);
        Set<Integer> closure = ownedValuationClosure(producers, pathIds, inv);
        Map<Integer, PriceQuote> quotes = tpRepo.loadCurrentTradeableQuotes(con, closure);
        Map<Integer, Integer> vendor = ItemRepository.vendorValues(itemRepo.loadItems(con, closure));
        CraftingSettings ordinary = new CraftingSettings(true, true, 0, false, false, false); // instant sell / instant buy
        PlannerContext pc = new PlannerContext(byOutput, quotes, ordinary, null).withVendorValues(vendor);
        return new craft.CraftingResolver().ownedValuer(pc);
    }

    private static Map<Integer, List<Recipe>> valuationProducers(List<Recipe> producers) {
        Map<Integer, List<Recipe>> byOutput = new HashMap<>();
        for (Recipe r : producers) byOutput.computeIfAbsent(r.outputItemId, k -> new java.util.ArrayList<>()).add(r);
        return byOutput;
    }

    /** Owned path items plus the ingredient closure beneath them across every alternative producer. */
    private static Set<Integer> ownedValuationClosure(List<Recipe> producers, Set<Integer> pathIds,
                                                      InventoryRepository.CoordinatedInventory inv) {
        Map<Integer, List<Recipe>> byOutput = valuationProducers(producers);
        Set<Integer> owned = new HashSet<>(inv.sellable().keySet());
        owned.addAll(inv.accountBound().keySet());
        inv.characterBound().values().forEach(m -> owned.addAll(m.keySet()));
        owned.retainAll(pathIds);
        Set<Integer> closure = new HashSet<>(owned);
        java.util.ArrayDeque<Integer> work = new java.util.ArrayDeque<>(owned);
        while (!work.isEmpty()) {
            for (Recipe r : byOutput.getOrDefault(work.poll(), List.of())) {
                for (Ingredient i : r.ingredients) if (closure.add(i.itemId)) work.add(i.itemId);
            }
        }
        return closure;
    }

    /**
     * The roster, inventory pools, quotes and item metadata captured for one operation. Both the
     * table calculation and one row's fresh detail use one captured set of inputs.
     */
    record CalculationInputs(List<CharacterCraftingProfile> roster,
                                     Map<Integer, Integer> sellableInventory,
                                     Map<Integer, Integer> accountBoundInventory,
                                     Map<String, Map<Integer, Integer>> characterBoundInventory,
                                     Map<Integer, PriceQuote> tp,
                                     Map<Integer, ItemRepository.ItemInfo> items,
                                     Map<Integer, Integer> wallet,
                                     Map<Integer, Integer> vendorValues) {
    }

    private Candidates loadCandidates(DiscChoice choice, CraftingSettings settings) throws SQLException {
        Connection con = session.connection();
        AccountScope scope = session.scope();
        List<Recipe> visibleRecipes;
        if (choice == null || choice.kind == DiscChoice.Kind.ALL) {
            visibleRecipes = recipeRepo.loadRecipes(con, scope, "All");
        } else if (choice.kind == DiscChoice.Kind.DISCIPLINE_ONLY) {
            visibleRecipes = recipeRepo.loadRecipes(con, scope, choice.discipline);
        } else { // CHAR_DISCIPLINE
            visibleRecipes = recipeRepo.loadRecipesForCharacter(con, scope, choice.charName, choice.discipline);
        }

        Set<Integer> allowedRecipeIds = visibleRecipes.stream()
                .map(r -> r.recipeId)
                .collect(Collectors.toSet());

        CraftingGraph graph;
        try {
            graph = graphCache.loadForSnapshot(con);
        } catch (Exception e) {
            throw new RuntimeException("Failed to load crafting graph cache", e);
        }

        List<Recipe> allRecipes = graph.getRecipes();
        return new Candidates(visibleRecipes, allRecipes, allowedRecipeIds);
    }

    private CalculationInputs loadCalculationInputs(DiscChoice choice,
                                                    CraftingSettings settings,
                                                    List<Recipe> allRecipes) throws SQLException {
        Set<Integer> itemIds = new HashSet<>();
        for (Recipe r : allRecipes) {
            itemIds.add(r.outputItemId);
            for (Ingredient ing : r.ingredients) {
                itemIds.add(ing.itemId);
            }
        }

        Connection con = session.connection();
        Map<Integer, PriceQuote> tp = tpRepo.loadTpQuotes(con, itemIds);
        Map<Integer, ItemRepository.ItemInfo> items = itemRepo.loadItems(con, itemIds);

        // Every scope uses the same per-step eligibility and ownership checks.
        List<CharacterCraftingProfile> roster = buildCoordinatedRoster(choice);
        Map<Integer, Integer> sellableInv = Map.of();
        Map<Integer, Integer> accountBoundInv = Map.of();
        Map<String, Map<Integer, Integer>> characterBoundInv = Map.of();
        if (settings.useOwnMats && !roster.isEmpty()) {
            Set<String> names = roster.stream().map(CharacterCraftingProfile::name).collect(Collectors.toSet());
            InventoryRepository.CoordinatedInventory inv = loadOwnedInventory(con, names, settings);
            sellableInv = inv.sellable();
            accountBoundInv = inv.accountBound();
            characterBoundInv = inv.characterBound();
        }

        // Wallet facts are optional and authority-gated: no grant/proof, no publication or a failed read all
        // leave null = unknown (never zero, never unlimited). Item-only recipes never look at it.
        Map<Integer, Integer> wallet = null;
        if (session.walletAuthorized() && allRecipes.stream().anyMatch(r -> !r.currencies.isEmpty())) {
            wallet = walletRepo.load(con, session.scope(), session.walletEvaluatedAt(), session.walletMaxAge()).orElse(null);
        }

        return new CalculationInputs(roster, sellableInv, accountBoundInv, characterBoundInv, tp,
                items, wallet, Map.copyOf(ItemRepository.vendorValues(items)));
    }

    private InventoryRepository.CoordinatedInventory loadOwnedInventory(Connection con, Set<String> names,
                                                                        CraftingSettings settings) throws SQLException {
        AccountScope scope = session.scope();
        if (settings.materialProtectionEnabled
                && (!settings.protectedBankItemIds.isEmpty() || !settings.protectedMaterialItemIds.isEmpty()
                    || settings.hasFiniteReservations())) {
            if (!settings.protectedCharacterQuantities.isEmpty()) {
                return invRepo.loadOwnedInventoryForCharacters(con, scope, names, settings.protectedBankItemIds,
                        settings.protectedMaterialItemIds, settings.protectedBankQuantities,
                        settings.protectedMaterialQuantities, settings.protectedBankAllocations, false,
                        settings.protectedCharacterQuantities, settings.protectedCharacterAllocations);
            }
            return invRepo.loadOwnedInventoryForCharacters(con, scope, names, settings.protectedBankItemIds, settings.protectedMaterialItemIds,
                    settings.protectedBankQuantities, settings.protectedMaterialQuantities, settings.protectedBankAllocations);
        }
        return invRepo.loadOwnedInventoryForCharacters(con, scope, names);
    }

    /**
     * Candidate characters for coordinated planning (DOMAIN_SPEC.md section 2.2.1): every synced
     * character's discipline ratings, restricted to characters who hold the chosen discipline
     * when a discipline is selected, and to the named character for a specific entry.
     * Ratings come from synced data, not the selector's display snapshot.
     */
    private List<CharacterCraftingProfile> buildCoordinatedRoster(DiscChoice choice) throws SQLException {
        Connection con = session.connection();
        Map<String, Map<String, Integer>> ratingByCharacter = new HashMap<>();
        AccountScope scope = session.scope();
        List<CharacterRepository.DiscRow> craftingRows = charRepo.loadAllCharacterCrafting(con, scope);
        for (CharacterRepository.DiscRow row : craftingRows) {
            ratingByCharacter.computeIfAbsent(row.charName, k -> new HashMap<>()).put(row.discipline, row.rating);
        }

        String requiredDiscipline = (choice != null && choice.kind != DiscChoice.Kind.ALL)
                ? choice.discipline
                : null;

        List<CharacterCraftingProfile> roster = new ArrayList<>();
        for (var e : ratingByCharacter.entrySet()) {
            if (choice != null && choice.kind == DiscChoice.Kind.CHAR_DISCIPLINE
                    && !e.getKey().equals(choice.charName)) continue;
            if (requiredDiscipline == null || e.getValue().containsKey(requiredDiscipline)) {
                Map<String, Integer> ratings = requiredDiscipline == null
                        ? e.getValue()
                        : Map.of(requiredDiscipline, e.getValue().get(requiredDiscipline));
                roster.add(new CharacterCraftingProfile(e.getKey(), ratings));
            }
        }
        return roster;
    }

    /**
     * The most recent reload()'s result for {@code recipeId} exactly as the planner produced it,
     * without building its resolution tree. For callers that only read the computed numbers (such
     * as the reload-summary counters logged to the console), since
     * {@link #getResultByRecipeId(int)}'s lazy tree build is expensive enough that doing it once
     * per visible recipe dominated page-load time (STORY-PERF-001). Returns {@code null} if
     * {@code recipeId} is not part of the most recent reload().
     */
    public CraftResult getRawResultByRecipeId(int recipeId) {
        return lastResultsByRecipeId.get(recipeId);
    }

    /**
     * Lazy per-recipe detail lookup (view calls this on row selection): returns the cached
     * coordinated result for {@code recipeId}, building and caching its resolution tree on first
     * request. Returns {@code null} if {@code recipeId} is not part of the most recent reload().
     */
    public CraftResult getResultByRecipeId(int recipeId) {
        CraftResult cr = lastResultsByRecipeId.get(recipeId);
        if (cr == null) return null;

        if (cr.tree != null) {
            return cr;
        }

        Node lazyTree = buildTreeForRecipeId(recipeId);

        CraftResult enriched = cr.withTree(lazyTree);

        Map<Integer, CraftResult> copy = new HashMap<>(lastResultsByRecipeId);
        copy.put(recipeId, enriched);
        lastResultsByRecipeId = copy;

        return enriched;
    }

    private Node buildTreeForRecipeId(int recipeId) {
        if (lastAllRecipes == null || lastAllRecipes.isEmpty() || lastSettings == null) {
            return null;
        }

        Recipe target = null;
        for (Recipe r : lastAllRecipes) {
            if (r.recipeId == recipeId) {
                target = r;
                break;
            }
        }

        if (target == null) return null;

        Map<Integer, List<Recipe>> recipesByOutput = new HashMap<>();
        for (Recipe r : lastAllRecipes) {
            recipesByOutput.computeIfAbsent(r.outputItemId, k -> new ArrayList<>()).add(r);
        }

        PlannerContext ctx = new PlannerContext(
                recipesByOutput,
                lastTp,
                lastSettings,
                lastAllowedRecipeIds,
                null
        );

        RecipeTreeBuilder treeBuilder = new RecipeTreeBuilder();
        return treeBuilder.buildTree(target, ctx);
    }
}
