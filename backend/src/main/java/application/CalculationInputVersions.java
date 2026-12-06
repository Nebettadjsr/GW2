package application;

import model.AccountScope;
import repo.AccountSourceStateRepository;
import repo.AccountSyncStateRepository;
import sync.tp.relevance.CraftingProfitItemCollector;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The input versions one Crafting Profit calculation was captured against, and their readers.
 *
 * <p>Both readers take the calculation's own {@link ProfitInputSession} connection, so the versions
 * reported come from the same database snapshot the calculation's data came from. Reading them
 * publishes nothing: no marker is written or advanced here, by a read or by task admission.
 */
public final class CalculationInputVersions {

    /**
     * The account sources Crafting Profit calculates from. Account Luck is deliberately absent: the
     * calculation does not use it, so requiring it would make the page wait on an unrelated fetch.
     */
    public static final Set<String> REQUIRED_ACCOUNT_SOURCES = Set.of(
            AccountSyncStateRepository.BANK,
            AccountSyncStateRepository.MATERIALS,
            AccountSyncStateRepository.RECIPES,
            AccountSyncStateRepository.CHARACTERS);

    /** Reads how much of the feature-relevant tradeable item set the shared quote cache answers. */
    public interface PriceCoverageReader {
        /**
         * The report for one account's required item set (STORY-APP-015).
         *
         * <p>Only the <em>required set</em> is account-derived - it comes from this account's recipe
         * knowledge. The quotes themselves stay global and shared, so two accounts requiring the same
         * item read the same quote and the same version. In-memory test ports may ignore both
         * arguments.
         */
        CalculationFreshness.PriceCoverage read(Connection con, AccountScope scope) throws SQLException;

        /**
         * As {@link #read(Connection, AccountScope)} when the calculation enabled Mystic Forge recipes: the required
         * set then also holds the catalog's item ids. Ports without Forge awareness fall back to the ordinary set.
         */
        /**
         * Coverage of exactly the explicit positive item ids (a selected Forge project's path), independent of the
         * ordinary set. Ports without it fall back to the ordinary scoped coverage.
         */
        default CalculationFreshness.PriceCoverage readExplicit(Connection con, AccountScope scope,
                                                                java.util.Set<Integer> itemIds) throws SQLException {
            return read(con, scope);
        }

        /** True when any explicit positive id lacks complete item metadata (names/icons/flags); independent of quote coverage. */
        default boolean metadataIncomplete(Connection con, java.util.Set<Integer> itemIds) throws SQLException {
            return false;
        }

        default CalculationFreshness.PriceCoverage read(Connection con, AccountScope scope, boolean allowForge)
                throws SQLException {
            return read(con, scope);
        }
    }

    /**
     * Coverage of the shared order books of a set of item ids, in the same {@link CalculationFreshness.PriceCoverage}
     * form as quote coverage (fresh = younger than ten minutes, stale = older, missing = never stored). The
     * {@code quoteVersion} digests every stored book of the set, so a changed book is a changed identity.
     */
    public static final class DatabaseOrderBookCoverageReader {

        public CalculationFreshness.PriceCoverage read(Connection con, java.util.Set<Integer> itemIds) throws SQLException {
            if (con == null) return CalculationFreshness.PriceCoverage.none();
            repo.tp.OrderBookRepository.Coverage c = repo.tp.OrderBookRepository.coverage(con, itemIds);
            if (c.requiredItems() == 0) return CalculationFreshness.PriceCoverage.none();
            return new CalculationFreshness.PriceCoverage(c.requiredItems(), c.freshItems(), c.staleItems(),
                    c.missingItems(), c.oldestFetchedAt(), c.newestFetchedAt(),
                    c.staleItems() == 0 && c.missingItems() == 0, c.version());
        }
    }

    /**
     * Reads one account's source markers, completion instant <em>and</em> generation.
     * Freshness identifies the captured account and source generations, never later live markers.
     *
     * <p>A generation is what a completion
     * instant cannot be: two publications of an unchanged payload may record the same instant, and a
     * timestamp is explicitly not a generation identifier - so the captured identity has to carry
     * the number the publication advanced.
     */
    public interface AccountSourceStateReader {
        /**
         * @param con    the calculation's pinned connection; never null for a scoped session
         * @param scope  the account whose markers are read
         * @return state per source; a source with no successful publication is absent
         */
        Map<String, AccountSourceStateRepository.SourceState> read(Connection con,
                                                                   AccountScope scope,
                                                                   Set<String> sources) throws SQLException;
    }

    private final String accountId;
    private final Map<String, Instant> accountVersions;
    private final Map<String, Long> accountGenerations;
    private final CalculationFreshness.PriceCoverage coverage;
    private final Duration accountMaxAge;
    private final Instant evaluatedAt;
    /** True when the request may read the wallet: the WALLET source then joins identity and freshness. */
    private boolean walletTracked;
    /** Fingerprint of the Mystic Forge catalog this calculation used, or null when Forge recipes are off. */
    private String forgeCatalogFingerprint;

    /**
     * Joins the bundled Forge catalog's content fingerprint to the identity of a calculation that enabled Forge
     * recipes, so a changed catalog can never read as the same generation. Null (Forge off) leaves the identity
     * exactly as it was.
     */
    /** True when this calculation enabled Mystic Forge recipes (its price demand then includes the catalog). */
    public boolean forgeEnabled() {
        return forgeCatalogFingerprint != null;
    }

    /** Explicit quote ids a selected Forge project depends on (empty for ordinary calculations). */
    private java.util.Set<Integer> projectPriceIds = java.util.Set.of();

    public java.util.Set<Integer> projectPriceIds() { return projectPriceIds; }

    private boolean projectMetadataIncomplete;

    /** True when a selected project's own path ids have missing/incomplete item metadata (needs admission even with fresh quotes). */
    public boolean projectMetadataIncomplete() { return projectMetadataIncomplete; }

    public CalculationInputVersions withProjectMetadataIncomplete(boolean incomplete) {
        this.projectMetadataIncomplete = incomplete;
        return this;
    }

    /**
     * Identity of one selected Forge project source: the Forge/Clover/vendor fact fingerprint, the project's own
     * item-id set and recipe. Quote changes enter through the coverage version over exactly those ids.
     */
    public CalculationInputVersions withProject(String fingerprint, java.util.Set<Integer> priceIds) {
        this.forgeCatalogFingerprint = fingerprint;
        this.projectPriceIds = java.util.Set.copyOf(priceIds);
        return this;
    }

    public CalculationInputVersions withForgeCatalog(String fingerprint) {
        this.forgeCatalogFingerprint = fingerprint;
        return this;
    }

    /**
     * Includes the optional wallet source in this capture's identity and freshness (only when the request is
     * authorized to read it). It never makes a calculation unusable: item-only access keeps working without it.
     */
    /**
     * Joins the coverage of the order books the calculation needed (DOMAIN_SPEC.md 20.1, AC-OB-10) to the identity
     * and the freshness verdict: a book arriving or changing is a different generation, and a missing or
     * older-than-ten-minutes book keeps the result provisional. {@code pendingItemIds} are the items to refresh.
     */
    public CalculationInputVersions withOrderBooks(CalculationFreshness.PriceCoverage coverage,
                                                   java.util.Set<Integer> pendingItemIds) {
        this.orderBookCoverage = coverage;
        this.orderBookPendingIds = java.util.Set.copyOf(pendingItemIds);
        return this;
    }

    private CalculationFreshness.PriceCoverage orderBookCoverage;
    private java.util.Set<Integer> orderBookPendingIds = java.util.Set.of();

    /** The order-book coverage joined by {@link #withOrderBooks}; null when none was joined. */
    public CalculationFreshness.PriceCoverage orderBookCoverage() {
        return orderBookCoverage;
    }

    /** True when no order book was needed or every needed one is fresh. */
    public boolean orderBooksCovered() {
        return orderBookCoverage == null || orderBookCoverage.covered();
    }

    /** The needed order books that are missing or older than ten minutes. */
    public java.util.Set<Integer> orderBookPendingIds() {
        return orderBookPendingIds;
    }

    public CalculationInputVersions withWalletTracked(boolean tracked) {
        this.walletTracked = tracked;
        return this;
    }

    public CalculationInputVersions(Map<String, Instant> accountVersions,
                                    CalculationFreshness.PriceCoverage coverage,
                                    Duration accountMaxAge,
                                    Instant evaluatedAt) {
        this(null, accountVersions, Map.of(), coverage, accountMaxAge, evaluatedAt);
    }

    /**
     * The captured versions of one account's inputs (STORY-APP-015).
     *
     * @param accountId          the account this capture belongs to, or null for an unscoped capture
     * @param accountGenerations the generation actually read per source, for the sources that had one
     */
    public CalculationInputVersions(String accountId,
                                    Map<String, Instant> accountVersions,
                                    Map<String, Long> accountGenerations,
                                    CalculationFreshness.PriceCoverage coverage,
                                    Duration accountMaxAge,
                                    Instant evaluatedAt) {
        this.accountId = accountId;
        this.accountVersions = Map.copyOf(accountVersions);
        this.accountGenerations = Map.copyOf(accountGenerations);
        this.coverage = coverage;
        this.accountMaxAge = accountMaxAge;
        this.evaluatedAt = evaluatedAt;
    }

    /** The account this capture belongs to, or null when it was taken through an unscoped session. */
    public String accountId() {
        return accountId;
    }

    /** The generation each required source had when this capture read it. */
    public Map<String, Long> accountGenerations() {
        return accountGenerations;
    }

    public CalculationFreshness.PriceCoverage coverage() {
        return coverage;
    }

    public Instant evaluatedAt() {
        return evaluatedAt;
    }

    /**
     * Whether a calculation can be performed from these versions at all.
     *
     * <p>Expiry is not a reason to refuse: an expired source still holds its last successfully
     * published data. A source that never completed is, because there is no data to calculate from
     * and inventing an empty one would silently answer "you own nothing". A source that completed
     * and contained nothing is usable, since synchronized emptiness is a real answer.
     */
    public boolean usable() {
        for (String source : REQUIRED_ACCOUNT_SOURCES) {
            if (accountVersions.get(source) == null) return false;
        }
        return true;
    }

    /** The required sources whose state is not {@link CalculationFreshness.SourceState#FRESH}. */
    public Set<String> sourcesNeedingRefresh() {
        Set<String> needing = new LinkedHashSet<>();
        for (CalculationFreshness.SourceFreshness source : accountSources()) {
            if (source.state() != CalculationFreshness.SourceState.FRESH) needing.add(source.source());
        }
        return needing;
    }

    /** Per-source state, in a stable order so two captures of one generation report identically. */
    public List<CalculationFreshness.SourceFreshness> accountSources() {
        List<CalculationFreshness.SourceFreshness> states = new ArrayList<>();
        for (String source : orderedSources(walletTracked)) {
            Instant fetchedAt = accountVersions.get(source);
            states.add(new CalculationFreshness.SourceFreshness(source, fetchedAt, stateOf(fetchedAt)));
        }
        return List.copyOf(states);
    }

    private CalculationFreshness.SourceState stateOf(Instant fetchedAt) {
        if (fetchedAt == null) return CalculationFreshness.SourceState.MISSING;
        return AccountDataFreshnessPolicy.isStale(java.util.Optional.of(fetchedAt), evaluatedAt, accountMaxAge)
                ? CalculationFreshness.SourceState.STALE
                : CalculationFreshness.SourceState.FRESH;
    }

    /** Every required account source is fresh and every required quote is inside the TP policy. */
    public boolean confirmedCurrent() {
        return sourcesNeedingRefresh().isEmpty() && coverage.covered() && !projectMetadataIncomplete
                && orderBooksCovered();
    }

    /**
     * Stable identity of this input generation: the required sources' completion instants, the
     * required item set's coverage boundaries and the version of the relevant quotes themselves.
     * Two captures with the same published versions and tracked wallet usability produce the same value.
     * Any change to an account version, wallet usability, the required item set or <em>any</em> relevant quote produces a
     * different one — which is what lets a detail response be recognised as explaining a different
     * generation than a row.
     *
     * <p>The quote version is what makes that true of a change the aggregates cannot see. A refresh
     * that refetches part of the required set leaves the counts and the oldest/newest instants
     * untouched whenever the refetched items are not the extremes, and a quote rewritten with new
     * numbers under the same instant changes no aggregate at all; both change the numbers the
     * calculation read, so both must change its identity. Without it, newer resolution detail could
     * be reported as a fresh explanation of an older row.
     *
     * <p>Not a secret and not a snapshot that can be retrieved: it names a generation, it does not
     * store one.
     */
    public String calculationId() {
        String base = inputsId();
        if (orderBookCoverage == null || orderBookCoverage.requiredItems() <= 0) return base;
        return base + ORDER_BOOK_SEPARATOR + digest("ob.required=" + orderBookCoverage.requiredItems()
                + ";ob.fresh=" + orderBookCoverage.freshItems()
                + ";ob.stale=" + orderBookCoverage.staleItems()
                + ";ob.missing=" + orderBookCoverage.missingItems()
                + ";ob.books=" + orderBookCoverage.quoteVersion());
    }

    /** Separates the account/quote part of a calculation id from its order-book part. */
    /** Generation of the valuation rules folded into every inputs identity. */
    public static final int CALCULATION_RULES_VERSION = 3;

    public static final char ORDER_BOOK_SEPARATOR = '.';

    /**
     * The part of a calculation id that does not depend on which rows needed order books. A table and the detail of
     * one of its rows need different sets of books, so only this part is comparable between them.
     */
    public static String inputsPart(String calculationId) {
        if (calculationId == null) return null;
        int at = calculationId.indexOf(ORDER_BOOK_SEPARATOR);
        return at < 0 ? calculationId : calculationId.substring(0, at);
    }

    /** The identity of the account sources and quotes alone, without order-book coverage. */
    public String inputsId() {
        // Valuation rules generation (STORY-DOM-025): owned value after the 15% fee and no
        // owned-first pass. Bump when a rule change alters results for unchanged inputs, so
        // results cached under the old rule are never served.
        StringBuilder material = new StringBuilder("rules=" + CALCULATION_RULES_VERSION + ";");
        // The account is part of the identity, not metadata beside it: two accounts whose sources
        // happen to have completed at the same instants are different input generations, and a
        // detail computed for one must never be reported as explaining the other's row.
        material.append("account=").append(accountId).append(';');
        for (String source : orderedSources(walletTracked)) {
            material.append(source).append('=').append(accountVersions.get(source))
                    .append('#').append(accountGenerations.get(source)).append(';');
            // An expired wallet is withheld, unlike stale item sources: expiry can change affordability
            // without a publication. Name that discrete state, not the continuously moving clock.
            if (AccountSyncStateRepository.WALLET.equals(source)) {
                material.append("wallet.state=").append(stateOf(accountVersions.get(source))).append(';');
            }
        }
        material.append("tp.required=").append(coverage.requiredItems()).append(';')
                .append("tp.fresh=").append(coverage.freshItems()).append(';')
                .append("tp.stale=").append(coverage.staleItems()).append(';')
                .append("tp.missing=").append(coverage.missingItems()).append(';')
                .append("tp.oldest=").append(coverage.oldestFetchedAt()).append(';')
                .append("tp.newest=").append(coverage.newestFetchedAt()).append(';')
                .append("tp.quotes=").append(coverage.quoteVersion());
        if (forgeCatalogFingerprint != null) material.append(";forge.catalog=").append(forgeCatalogFingerprint);
        return digest(material.toString());
    }

    private static List<String> orderedSources(boolean withWallet) {
        List<String> ordered = new ArrayList<>(REQUIRED_ACCOUNT_SOURCES);
        if (withWallet) ordered.add(AccountSyncStateRepository.WALLET);
        ordered.sort(String::compareTo);
        return ordered;
    }

    private static String digest(String material) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(material.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(32);
            for (int i = 0; i < 16; i++) hex.append(String.format("%02x", hash[i]));
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", impossible);
        }
    }

    /**
     * Reads one account's markers through {@code repo.AccountSourceStateRepository} (STORY-APP-015).
     *
     * <p>One statement for every required source, issued on the calculation's own connection, so
     * every marker comes from the same point of the same snapshot as the data. A pure {@code SELECT}:
     * capturing freshness never creates it.
     */
    public static final class DatabaseAccountSourceStateReader implements AccountSourceStateReader {

        private final AccountSourceStateRepository markers = new AccountSourceStateRepository();

        @Override
        public Map<String, AccountSourceStateRepository.SourceState> read(Connection con,
                                                                          AccountScope scope,
                                                                          Set<String> sources)
                throws SQLException {
            if (con == null) return Map.of();
            return markers.readAll(con, scope, sources);
        }
    }

    /**
     * Reads coverage through the same relevance definition the refresh selects by, so a reported gap
     * and the work admitted to close it can never describe different item sets.
     */
    public static final class DatabasePriceCoverageReader implements PriceCoverageReader {

        private final CraftingProfitItemCollector collector = new CraftingProfitItemCollector();

        @Override
        public CalculationFreshness.PriceCoverage read(Connection con, AccountScope scope) throws SQLException {
            if (con == null) return CalculationFreshness.PriceCoverage.none();
            return map(collector.coverage(con, scope));
        }

        @Override
        public boolean metadataIncomplete(Connection con, java.util.Set<Integer> itemIds) throws SQLException {
            return con != null && !sync.IconSync.incompleteIds(con, itemIds).isEmpty();
        }

        @Override
        public CalculationFreshness.PriceCoverage readExplicit(Connection con, AccountScope scope,
                                                               java.util.Set<Integer> itemIds) throws SQLException {
            if (con == null) return CalculationFreshness.PriceCoverage.none();
            return map(collector.coverageExplicit(con, itemIds));
        }

        @Override
        public CalculationFreshness.PriceCoverage read(Connection con, AccountScope scope, boolean allowForge)
                throws SQLException {
            if (con == null) return CalculationFreshness.PriceCoverage.none();
            if (!allowForge) return read(con, scope);
            return map(collector.coverage(con, scope, parser.MysticForgeCatalogLoader.bundled().itemIds()));
        }

        private static CalculationFreshness.PriceCoverage map(CraftingProfitItemCollector.Coverage coverage) {
            return new CalculationFreshness.PriceCoverage(
                    coverage.requiredItems(),
                    coverage.freshItems(),
                    coverage.staleItems(),
                    coverage.missingItems(),
                    coverage.oldestFetchedAt(),
                    coverage.newestFetchedAt(),
                    coverage.covered(),
                    coverage.quoteVersion());
        }
    }
}
