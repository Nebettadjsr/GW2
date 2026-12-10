package craft;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * A validated Mystic Forge recipe snapshot as a plain domain value (no JSON/classpath/filesystem concerns;
 * {@code parser.MysticForgeCatalogLoader} reads the bundled snapshot generated offline from the ArenaNet-hosted
 * GW2 Wiki by {@code backend/tools/mystic-forge/generate_catalog.py}; the backend never calls the Wiki at runtime).
 * Content: GW2 Wiki contributors, GFDL 1.3; game assets remain ArenaNet's. Coverage, exclusions and any load
 * problem are exposed so the snapshot is never mistaken for "all Forge recipes" and a broken resource is observable.
 */
public final class MysticForgeCatalog {

    /** Where one recipe came from: its Wiki page/subobject and the page revision the facts were captured at. */
    public record Provenance(String page, long revision) {
        /** The catalogue page title without the "#recipeN" section. */
        public String pageTitle() { return page.split("#")[0]; }

        /** The wiki link of the recipe's catalogue page (title with its level, rarity or weight suffix). */
        public String wikiUrl() { return MysticForgeCatalog.wikiUrl(pageTitle()); }
    }

    /** The one place a wiki page title becomes a link. */
    public static String wikiUrl(String title) {
        return "https://wiki.guildwars2.com/wiki/" + java.net.URLEncoder.encode(title.replace(' ', '_'),
                java.nio.charset.StandardCharsets.UTF_8);
    }

    /** Source row accounting: strict totals plus the reason every excluded row was left out. */
    public record Coverage(int sourceRows, int includedRecipes, int fixedOutput, int expectedYield,
                           Map<String, Integer> excludedByReason) {
        public Coverage {
            excludedByReason = Map.copyOf(excludedByReason);
        }
    }

    /** Name, icon, rarity, type and gear subtype of one item as captured in the catalogue; unknown fields are null. */
    /** {@code level} and {@code stats} (API infix attribute ids such as Precision, in API order) are null when unknown. */
    public record CatalogItem(String name, String icon, String rarity, String type, String subtype, String weightClass,
                              Integer level, List<String> stats, String source) {
        public CatalogItem(String name, String icon, String rarity, String type, String subtype, String weightClass, String source) {
            this(name, icon, rarity, type, subtype, weightClass, null, null, source);
        }
    }

    public static final String STATUS_OK = "ok";

    private final List<Recipe> recipes;
    private final Map<Integer, Provenance> provenance;
    private final Coverage coverage;
    private final String source;
    private final String license;
    private final String status;
    private final Map<Integer, CatalogItem> items;
    private final Map<Integer, List<ItemAcquisition>> acquisitions;
    private final String fingerprint;

    public MysticForgeCatalog(List<Recipe> recipes, int excludedCount, String source) {
        this(recipes, Map.of(), new Coverage(recipes.size() + excludedCount, recipes.size(),
                (int) recipes.stream().filter(r -> !r.hasExpectedYield() && !r.unknownQuantity && !r.isRandomItem()).count(),
                (int) recipes.stream().filter(Recipe::hasExpectedYield).count(),
                excludedCount == 0 ? Map.of() : Map.of("unspecified", excludedCount)), source, "", STATUS_OK);
    }

    public MysticForgeCatalog(List<Recipe> recipes, Map<Integer, Provenance> provenance, Coverage coverage,
                              String source, String license, String status) {
        this(recipes, provenance, coverage, source, license, status, Map.of());
    }

    public MysticForgeCatalog(List<Recipe> recipes, Map<Integer, Provenance> provenance, Coverage coverage,
                              String source, String license, String status, Map<Integer, CatalogItem> items) {
        this(recipes, provenance, coverage, source, license, status, items, Map.of());
    }

    public MysticForgeCatalog(List<Recipe> recipes, Map<Integer, Provenance> provenance, Coverage coverage,
                              String source, String license, String status, Map<Integer, CatalogItem> items,
                              Map<Integer, List<ItemAcquisition>> acquisitions) {
        this.items = Map.copyOf(items);
        this.acquisitions = Map.copyOf(acquisitions);
        this.recipes = List.copyOf(recipes);
        this.provenance = Map.copyOf(provenance);
        this.coverage = coverage;
        this.source = source;
        this.license = license;
        this.status = status;
        this.fingerprint = computeFingerprint();
    }

    /** An empty catalog standing for a missing/unreadable/invalid resource; {@code problem} says why. */
    public static MysticForgeCatalog unavailable(String problem) {
        return new MysticForgeCatalog(List.of(), Map.of(), new Coverage(0, 0, 0, 0, Map.of()), "", "", problem);
    }

    public List<Recipe> recipes() { return recipes; }
    /** The catalogue's item table by item id (no consumer yet); empty for an unavailable catalogue. */
    public Map<Integer, CatalogItem> items() { return items; }
    /** Wiki acquisition entries by item id, display only; items without entries are absent. */
    public Map<Integer, List<ItemAcquisition>> acquisitions() { return acquisitions; }
    public int excludedCount() { return coverage.sourceRows() - coverage.includedRecipes(); }
    public String source() { return source; }

    /**
     * Every real (positive) Trading Post item id the catalog's recipes produce or consume, sorted. Forge recipe ids
     * are catalog-internal negatives and are never part of this set, so they can never reach an ArenaNet request.
     */
    public java.util.SortedSet<Integer> itemIds() {
        java.util.TreeSet<Integer> ids = new java.util.TreeSet<>();
        for (Recipe r : recipes) {
            if (r.outputItemId > 0) ids.add(r.outputItemId);
            for (int id : r.possibleOutputs) if (id > 0) ids.add(id);
            for (Ingredient i : r.ingredients) if (i.itemId > 0) ids.add(i.itemId);
        }
        return ids;
    }
    public String license() { return license; }
    public Coverage coverage() { return coverage; }
    public Provenance provenance(int recipeId) { return provenance.get(recipeId); }
    /** {@link #STATUS_OK} or the reason the resource supplied no recipes. */
    public String status() { return status; }
    public boolean isUsable() { return STATUS_OK.equals(status); }

    /** Stable SHA-256 over every meaningful fact (recipes, yields, provenance, status) for cache identity. */
    public String fingerprint() { return fingerprint; }

    private String computeFingerprint() {
        StringBuilder sb = new StringBuilder("forge-catalog-v3|").append(status).append('|').append(source);
        Map<Integer, Recipe> sorted = new TreeMap<>();
        for (Recipe r : recipes) sorted.put(r.recipeId, r);
        for (Recipe r : sorted.values()) {
            sb.append("\nR").append(r.recipeId).append(':').append(r.outputItemId).append('x').append(r.outputCount);
            if (r.expectedYield != null) {
                sb.append(' ').append(r.expectedYield.meanSource()).append(" Y").append(r.expectedYield.mean().stripTrailingZeros().toPlainString())
                        .append('/').append(r.expectedYield.min()).append('/').append(r.expectedYield.max());
                for (ExpectedYield.Amount a : r.expectedYield.amounts()) {
                    sb.append(" A").append(a.count()).append(a.chance() == null ? "" : "@" + a.chance().stripTrailingZeros().toPlainString())
                            .append(a.rare() ? "r" : "").append(a.approximate() ? "~" : "");
                }
            }
            if (r.unknownQuantity) sb.append(" UNKNOWN_QUANTITY");
            if (r.isRandomItem()) sb.append(" RANDOM_ITEM").append(r.possibleOutputs);
            for (Ingredient i : r.ingredients) sb.append(" I").append(i.itemId).append('x').append(i.count);
            for (CurrencyRequirement c : r.currencies) sb.append(" C").append(c);
            for (CategoryRequirement c : r.categories) sb.append(" K").append(c);
            Provenance p = provenance.get(r.recipeId);
            if (p != null) sb.append(" P").append(p.page()).append('@').append(p.revision());
        }
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            return recipes.size() + ":" + HexFormat.of().formatHex(d, 0, 16);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
