package parser;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import craft.CategoryRequirement;
import craft.CategoryRules;
import craft.ExpectedYield;
import craft.Ingredient;
import craft.ItemAcquisition;
import craft.MysticForgeCatalog;
import craft.Recipe;
import craft.RecipeSource;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Reads the bundled Mystic Forge snapshot (schema 3, written by {@code backend/tools/mystic-forge/generate_catalog.py})
 * into the domain {@link MysticForgeCatalog}. Scalars are strictly typed (no coercion of {@code 1.5} or {@code "1"}),
 * a recipe that fails any check is rejected with a counted reason, and every copy of a duplicated identity is
 * rejected (no arbitrary "first" version stays usable). A missing/unreadable/wrong-schema resource yields an empty
 * catalog whose {@code status()} names the problem and which is logged - it never supplies a recipe.
 */
public final class MysticForgeCatalogLoader {

    public static final String RESOURCE = "/mystic-forge/catalog.json";
    private static final System.Logger LOG = System.getLogger(MysticForgeCatalogLoader.class.getName());
    private static final String UNKNOWN_QUANTITY = "UNKNOWN_QUANTITY";
    private static final String RANDOM_ITEM = "RANDOM_ITEM";
    private static final Pattern DECIMAL = Pattern.compile("\\d{1,6}(\\.\\d{1,6})?");

    /** Marker for a malformed acquisition source; declared before {@link #BUNDLED} so class initialisation can use it. */
    private static final ItemAcquisition.Source NOT_A_SOURCE = new ItemAcquisition.Source("", "", null);

    private static final MysticForgeCatalog BUNDLED = load(RESOURCE);

    private MysticForgeCatalogLoader() { }

    public static MysticForgeCatalog bundled() { return BUNDLED; }

    /**
     * Every item id the bundled Forge catalogue, Clover references and verified vendor facts mention (outputs and
     * inputs): the Forge share of the EXISTING global metadata refresh selection, so a fresh database can name and
     * icon Forge-only, non-tradable items.
     */
    public static java.util.Set<Integer> referencedItemIds() {
        java.util.Set<Integer> ids = new java.util.TreeSet<>();
        java.util.List<craft.Recipe> all = new java.util.ArrayList<>(BUNDLED.recipes());
        all.addAll(craft.VendorAcquisitions.recipes());
        for (craft.Recipe r : all) {
            ids.add(r.outputItemId);
            ids.addAll(r.possibleOutputs);
            for (craft.Ingredient i : r.ingredients) ids.add(i.itemId);
        }
        for (var ref : craft.ForgeReferenceRecipes.all()) {
            ids.add(ref.outputItemId());
            for (craft.Ingredient i : ref.ingredients()) ids.add(i.itemId);
        }
        ids.removeIf(id -> id <= 0);
        return ids;
    }

    static MysticForgeCatalog load(String resource) {
        try (InputStream in = MysticForgeCatalogLoader.class.getResourceAsStream(resource)) {
            if (in == null) return failed("missing resource " + resource, null);
            return fromJson(new ObjectMapper().readTree(in));
        } catch (IOException | RuntimeException e) {
            return failed("unreadable resource " + resource + ": " + e.getMessage(), e);
        }
    }

    private static MysticForgeCatalog failed(String problem, Throwable cause) {
        LOG.log(System.Logger.Level.ERROR, "Mystic Forge catalog unavailable: " + problem, cause);
        return MysticForgeCatalog.unavailable(problem);
    }

    public static MysticForgeCatalog fromJson(JsonNode root) {
        if (root == null || !root.isObject() || !root.path("schemaVersion").isInt()
                || root.path("schemaVersion").intValue() != 3 || !root.path("recipes").isArray()) {
            return failed("not a schema 3 catalog", null);
        }
        Map<Integer, MysticForgeCatalog.CatalogItem> items = new TreeMap<>();
        Map<Integer, List<ItemAcquisition>> acquisitions = new TreeMap<>();
        String itemsProblem = itemsProblem(root.path("items"), items, acquisitions);
        if (itemsProblem != null) return failed(itemsProblem, null);
        Map<Integer, Integer> idCounts = new HashMap<>();
        for (JsonNode r : root.path("recipes")) {
            JsonNode id = r.path("forgeId");
            if (id.isInt()) idCounts.merge(id.intValue(), 1, Integer::sum);
        }
        List<Recipe> out = new ArrayList<>();
        Map<Integer, MysticForgeCatalog.Provenance> provenance = new LinkedHashMap<>();
        Map<String, Integer> rejected = new TreeMap<>();
        for (JsonNode r : root.path("recipes")) {
            String problem = problem(r, idCounts);
            if (problem != null) {
                rejected.merge(problem, 1, Integer::sum);
                continue;
            }
            Recipe recipe = toRecipe(r);
            out.add(recipe);
            provenance.put(recipe.recipeId, new MysticForgeCatalog.Provenance(
                    r.path("page").textValue(), r.path("revision").longValue()));
        }
        Map<String, Integer> excluded = new TreeMap<>();
        JsonNode cov = root.path("coverage");
        JsonNode by = cov.path("excludedByReason");
        if (by.isObject()) by.fields().forEachRemaining(e -> { if (e.getValue().isInt()) excluded.merge(e.getKey(), e.getValue().intValue(), Integer::sum); });
        rejected.forEach((k, v) -> excluded.merge("rejected at load: " + k, v, Integer::sum));
        if (!rejected.isEmpty()) {
            LOG.log(System.Logger.Level.WARNING, "Mystic Forge catalog rejected recipes at load: " + rejected);
        }
        int expected = (int) out.stream().filter(Recipe::hasExpectedYield).count();
        int fixed = (int) out.stream().filter(x -> !x.hasExpectedYield() && !x.unknownQuantity && !x.isRandomItem()).count();
        int sourceRows = cov.path("sourceRows").isInt() ? cov.path("sourceRows").intValue() : out.size();
        var coverage = new MysticForgeCatalog.Coverage(sourceRows, out.size(), fixed, expected, excluded);
        JsonNode src = root.path("source");
        return new MysticForgeCatalog(out, provenance, coverage, src.path("name").asText("") + " " + src.path("url").asText(""),
                src.path("license").asText(""), MysticForgeCatalog.STATUS_OK, items, acquisitions);
    }

    /**
     * Reads the item table {@code {"<id>": {name, icon, rarity, type, subtype, weightClass, level, stats, source API|WIKI}}} into {@code out}; the
     * text fields, level and stats may be null. Returns the problem when the table or an entry is malformed, else null.
     */
    private static String itemsProblem(JsonNode table, Map<Integer, MysticForgeCatalog.CatalogItem> out,
                                       Map<Integer, List<ItemAcquisition>> acquisitions) {
        if (!table.isObject()) return "catalog has no item table";
        for (var e : (Iterable<Map.Entry<String, JsonNode>>) table::fields) {
            if (!e.getKey().matches("[1-9]\\d{0,9}")) return "item table key is not a positive id: " + e.getKey();
            JsonNode n = e.getValue();
            String source = n.path("source").textValue();
            if (!n.isObject() || !("API".equals(source) || "WIKI".equals(source))) return "item " + e.getKey() + " has no valid source";
            for (String field : List.of("name", "icon", "rarity", "type", "subtype", "weightClass")) {
                if (!n.has(field) || !(n.get(field).isNull() || n.get(field).isTextual())) {
                    return "item " + e.getKey() + " has a malformed " + field;
                }
            }
            JsonNode level = n.path("level");
            JsonNode statNodes = n.path("stats");
            if (!(level.isMissingNode() || level.isNull() || level.isInt())
                    || !(statNodes.isMissingNode() || statNodes.isNull() || statNodes.isArray())) {
                return "item " + e.getKey() + " has a malformed level or stats";
            }
            List<String> stats = null;
            if (statNodes.isArray()) {
                stats = new ArrayList<>();
                for (JsonNode stat : statNodes) stats.add(stat.asText());
            }
            out.put(Integer.parseInt(e.getKey()), new MysticForgeCatalog.CatalogItem(n.get("name").textValue(), n.get("icon").textValue(),
                    n.get("rarity").textValue(), n.get("type").textValue(), n.get("subtype").textValue(),
                    n.get("weightClass").textValue(), level.isInt() ? level.intValue() : null, stats, source));
            JsonNode acquisition = n.get("acquisition");
            if (acquisition != null) {
                List<ItemAcquisition> list = new ArrayList<>();
                if (!acquisition.isArray()) return "item " + e.getKey() + " has a malformed acquisition";
                for (JsonNode a : acquisition) {
                    ItemAcquisition entry = acquisitionEntry(a);
                    if (entry == null) return "item " + e.getKey() + " has a malformed acquisition";
                    if (!isPlaceholder(entry, n.get("name").textValue())) list.add(entry);
                }
                if (!list.isEmpty()) acquisitions.put(Integer.parseInt(e.getKey()), list);
            }
        }
        return null;
    }

    /** The wiki's unknown-origin placeholder: kind OTHER, the item's own name and no icon. It says nothing, so it is dropped unless it carries a verified note. */
    private static boolean isPlaceholder(ItemAcquisition entry, String itemName) {
        return "OTHER".equals(entry.kind()) && entry.name().equals(itemName) && entry.icon() == null
                && entry.note() == null;
    }

    /**
     * One acquisition entry {@code {kind, name, link, icon, category, requirements, prerequisite, cost, disciplines, level}};
     * null when any part is malformed (the catalogue is then unavailable).
     */
    private static ItemAcquisition acquisitionEntry(JsonNode a) {
        if (!a.isObject() || !text(a, "name") || !text(a, "link") || !textOrNull(a, "icon")) return null;
        if (!a.path("kind").isTextual() || !ItemAcquisition.KINDS.contains(a.path("kind").textValue())) return null;
        JsonNode level = a.get("level");
        if (level == null || !(level.isNull() || level.isInt() && level.intValue() >= 0)) return null;
        ItemAcquisition.Source category = acquisitionSource(a.get("category"));
        ItemAcquisition.Source prerequisite = acquisitionSource(a.get("prerequisite"));
        if (category == NOT_A_SOURCE || prerequisite == NOT_A_SOURCE) return null;
        List<ItemAcquisition.Requirement> requirements = new ArrayList<>();
        JsonNode reqs = a.get("requirements");
        if (reqs == null || !reqs.isArray()) return null;
        for (JsonNode r : reqs) {
            JsonNode id = r.get("itemId");
            if (!r.isObject() || id == null || !(id.isNull() || posInt(id)) || !text(r, "name") || !posInt(r.path("count"))
                    || !text(r, "link") || !textOrNull(r, "icon")) return null;
            requirements.add(new ItemAcquisition.Requirement(id.isNull() ? null : id.intValue(), r.path("name").textValue(),
                    r.path("count").intValue(), r.path("link").textValue(), r.path("icon").textValue()));
        }
        List<ItemAcquisition.Cost> costs = new ArrayList<>();
        JsonNode cs = a.get("cost");
        if (cs == null || !cs.isArray()) return null;
        for (JsonNode c : cs) {
            if (!c.isObject() || !posInt(c.path("count")) || !text(c, "name") || !text(c, "link") || !textOrNull(c, "icon")) return null;
            costs.add(new ItemAcquisition.Cost(c.path("count").intValue(), c.path("name").textValue(),
                    c.path("link").textValue(), c.path("icon").textValue()));
        }
        List<ItemAcquisition.Discipline> disciplines = new ArrayList<>();
        JsonNode ds = a.get("disciplines");
        if (ds == null || !ds.isArray()) return null;
        for (JsonNode d : ds) {
            if (!d.isObject() || !text(d, "name") || !textOrNull(d, "icon")) return null;
            disciplines.add(new ItemAcquisition.Discipline(d.path("name").textValue(), d.path("icon").textValue()));
        }
        return new ItemAcquisition(a.path("kind").textValue(), a.path("name").textValue(), a.path("link").textValue(),
                a.path("icon").textValue(), category, requirements, prerequisite, costs, disciplines,
                level.isNull() ? null : level.intValue(), a.path("note").textValue(), a.path("discontinued").asBoolean(false));
    }

    /** null for an absent/null node, {@link #NOT_A_SOURCE} when malformed. */
    private static ItemAcquisition.Source acquisitionSource(JsonNode n) {
        if (n == null) return NOT_A_SOURCE;
        if (n.isNull()) return null;
        if (!n.isObject() || !text(n, "name") || !text(n, "link") || !textOrNull(n, "icon")) return NOT_A_SOURCE;
        return new ItemAcquisition.Source(n.path("name").textValue(), n.path("link").textValue(), n.path("icon").textValue());
    }

    private static boolean text(JsonNode n, String field) {
        return n.path(field).isTextual() && !n.path(field).textValue().isBlank();
    }

    private static boolean textOrNull(JsonNode n, String field) {
        return n.has(field) && (n.get(field).isNull() || n.get(field).isTextual());
    }

    private static ExpectedYield.MeanSource meanSource(JsonNode y) {
        for (ExpectedYield.MeanSource s : ExpectedYield.MeanSource.values()) {
            if (s.name().equals(y.path("meanSource").textValue())) return s;
        }
        return null;
    }

    private static boolean posInt(JsonNode n) { return n.isInt() && n.intValue() > 0; }

    /** Reason a recipe node is not valid, or null. */
    private static String problem(JsonNode r, Map<Integer, Integer> idCounts) {
        if (!r.isObject()) return "recipe is not an object";
        if (!posInt(r.path("forgeId"))) return "forgeId is not a positive integer";
        if (idCounts.get(r.path("forgeId").intValue()) > 1) return "duplicate forgeId";
        if (!posInt(r.path("outputItemId"))) return "outputItemId is not a positive integer";
        if (!posInt(r.path("outputCount"))) return "outputCount is not a positive integer";
        if (!r.path("page").isTextual() || r.path("page").textValue().isBlank()) return "missing source page";
        if (!r.path("revision").isIntegralNumber() || r.path("revision").longValue() <= 0) return "missing source revision";
        JsonNode ing = r.path("ingredients");
        JsonNode categories = r.get("categoryIngredients");
        String categoryProblem = categoriesProblem(categories);
        if (categoryProblem != null) return categoryProblem;
        boolean hasCategories = categories != null && !categories.isEmpty();
        if (!ing.isArray() || ing.isEmpty() && !hasCategories) return "no ingredients";
        Set<Integer> items = new HashSet<>();
        for (JsonNode i : ing) {
            if (!i.isArray() || i.size() != 2 || !posInt(i.get(0)) || !posInt(i.get(1))) return "ingredient is not [positive id, positive count]";
            if (!items.add(i.get(0).intValue())) return "repeated ingredient item";
        }
        JsonNode kind = r.get("outputKind");
        if (kind != null && !kind.isTextual()) return "malformed outputKind";
        boolean unknown = kind != null && UNKNOWN_QUANTITY.equals(kind.textValue());
        boolean randomItem = kind != null && RANDOM_ITEM.equals(kind.textValue());
        if (kind != null && !unknown && !randomItem && !"FIXED".equals(kind.textValue())) return "unknown outputKind";
        JsonNode y = r.get("yield");
        if (unknown && y != null) return "unknown-quantity recipe has a yield";
        if (randomItem && y != null) return "random-item recipe has a yield";
        if (randomItem) {
            String outputsProblem = outputsProblem(r.get("outputs"), r.path("outputItemId").intValue());
            if (outputsProblem != null) return outputsProblem;
        } else if (r.has("outputs")) {
            return "outputs on a recipe that is not a random item";
        }
        if (y != null) {
            if (!y.isObject() || !y.path("mean").isTextual() || !DECIMAL.matcher(y.path("mean").textValue()).matches()
                    || !posInt(y.path("min")) || !posInt(y.path("max"))) {
                return "malformed expected yield";
            }
            if (!y.path("meanSource").isTextual()) return "malformed meanSource";
            ExpectedYield.MeanSource source = meanSource(y);
            if (source == null) return "unknown meanSource";
            if (source == ExpectedYield.MeanSource.WIKI && !y.path("category").isTextual()) return "malformed expected yield";
            String amountsProblem = amountsProblem(y, source);
            if (amountsProblem != null) return amountsProblem;
            if (y.path("min").intValue() != r.path("outputCount").intValue()) return "yield min differs from outputCount";
            try {
                ExpectedYield.of(y.path("mean").textValue(), y.path("min").intValue(), y.path("max").intValue(), source);
            } catch (IllegalArgumentException e) {
                return "yield mean outside min..max";
            }
        }
        return null;
    }

    /** Reason the amounts of a DISCRETE/TYPICAL yield are invalid (also: amounts on any other source, a wrong mean), or null. */
    private static String amountsProblem(JsonNode y, ExpectedYield.MeanSource source) {
        boolean discrete = source == ExpectedYield.MeanSource.DISCRETE;
        if (!discrete && source != ExpectedYield.MeanSource.TYPICAL) return y.has("amounts") ? "amounts on a yield that is not DISCRETE or TYPICAL" : null;
        List<ExpectedYield.Amount> amounts = amounts(y.get("amounts"));
        if (amounts == null || amounts.size() < (discrete ? 2 : 1) || !discrete && amounts.size() != 1) return "malformed yield amounts";
        boolean chances = amounts.get(0).chance() != null;
        BigDecimal sum = BigDecimal.ZERO;
        int previous = 0;
        for (ExpectedYield.Amount a : amounts) {
            if (a.count() <= previous) return "yield amounts are not distinct ascending positive counts";
            previous = a.count();
            if ((a.chance() != null) != chances) return "yield amounts mix chances and no chances";
            if (chances) sum = sum.add(a.chance());
        }
        if (chances && sum.subtract(BigDecimal.ONE).abs().compareTo(new BigDecimal("0.001")) > 0) return "yield chances do not sum to 1";
        if (y.path("mean").textValue() == null || new BigDecimal(y.path("mean").textValue()).compareTo(amountsMean(amounts)) != 0) {
            return "yield mean differs from its amounts";
        }
        return null;
    }

    /** Mean rule: sum(count x chance) to 2 decimals when every amount has a chance, else the first non-rare count. */
    private static BigDecimal amountsMean(List<ExpectedYield.Amount> amounts) {
        if (amounts.get(0).chance() != null) {
            BigDecimal sum = BigDecimal.ZERO;
            for (ExpectedYield.Amount a : amounts) sum = sum.add(BigDecimal.valueOf(a.count()).multiply(a.chance()));
            return sum.setScale(2, java.math.RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(amounts.stream().filter(a -> !a.rare()).findFirst().orElse(amounts.get(0)).count());
    }

    /** The amounts array, or null when it is missing or any entry is malformed (chance a decimal string in (0, 1]). */
    private static List<ExpectedYield.Amount> amounts(JsonNode node) {
        if (node == null || !node.isArray()) return null;
        List<ExpectedYield.Amount> out = new ArrayList<>();
        for (JsonNode a : node) {
            if (!a.isObject() || !posInt(a.path("count"))) return null;
            BigDecimal chance = null;
            if (a.has("chance")) {
                if (!a.path("chance").isTextual() || !DECIMAL.matcher(a.path("chance").textValue()).matches()) return null;
                chance = new BigDecimal(a.path("chance").textValue());
                if (chance.signum() <= 0 || chance.compareTo(BigDecimal.ONE) > 0) return null;
            }
            if (a.has("rare") && !a.path("rare").isBoolean() || a.has("approximate") && !a.path("approximate").isBoolean()) return null;
            out.add(new ExpectedYield.Amount(a.path("count").intValue(), chance, a.path("rare").asBoolean(), a.path("approximate").asBoolean()));
        }
        return out;
    }

    /** Reason the optional category ingredients ({@code [{"name", "count", "wikiPage", optional "rule"}]}) are invalid, or null. */
    private static String categoriesProblem(JsonNode categories) {
        if (categories == null) return null;
        if (!categories.isArray()) return "malformed category ingredients";
        Set<String> names = new HashSet<>();
        for (JsonNode c : categories) {
            if (!c.isObject()) return "category ingredient is not an object";
            if (!c.path("name").isTextual() || c.path("name").textValue().isBlank()) return "category ingredient has an empty name";
            if (!posInt(c.path("count"))) return "category ingredient has a nonpositive count";
            if (!c.path("wikiPage").isTextual() || c.path("wikiPage").textValue().isBlank()) return "category ingredient has no wiki page";
            JsonNode rule = c.get("rule");
            if (rule != null && !(rule.isTextual() && CategoryRequirement.SAME_NAME.equals(rule.textValue()))) {
                return "category ingredient has an unknown rule";
            }
            if (rule == null && !CategoryRules.isKnown(c.path("name").textValue())) return "category ingredient has an unknown rule";
            if (!names.add(c.path("name").textValue().trim().toLowerCase(java.util.Locale.ROOT))) return "repeated category ingredient";
        }
        return null;
    }

    /** Reason the possible outputs of a random item are invalid, or null. */
    private static String outputsProblem(JsonNode outputs, int outputItemId) {
        if (outputs == null || !outputs.isArray() || outputs.size() < 2) return "random item has fewer than two outputs";
        Set<Integer> ids = new HashSet<>();
        for (JsonNode o : outputs) {
            if (!o.isObject() || !posInt(o.path("itemId"))) return "random item output is not an object with a positive itemId";
            if (!ids.add(o.path("itemId").intValue())) return "random item has duplicate outputs";
            JsonNode chance = o.get("chance");
            if (chance != null && !validChance(chance)) return "random item output has a bad chance";
        }
        if (!ids.contains(outputItemId)) return "random item outputs lack the output item";
        return null;
    }

    /** A decimal string in (0, 1]. */
    private static boolean validChance(JsonNode chance) {
        if (!chance.isTextual() || !DECIMAL.matcher(chance.textValue()).matches()) return false;
        BigDecimal value = new BigDecimal(chance.textValue());
        return value.signum() > 0 && value.compareTo(BigDecimal.ONE) <= 0;
    }

    private static Recipe toRecipe(JsonNode r) {
        List<CategoryRequirement> categories = new ArrayList<>();
        for (JsonNode c : r.path("categoryIngredients")) {
            categories.add(new CategoryRequirement(c.path("name").textValue().trim(), c.path("count").intValue(),
                    c.path("wikiPage").textValue(), c.path("rule").textValue()));
        }
        return baseRecipe(r).withCategories(categories);
    }

    private static Recipe baseRecipe(JsonNode r) {
        List<Ingredient> ingredients = new ArrayList<>();
        for (JsonNode i : r.path("ingredients")) ingredients.add(new Ingredient(i.get(0).intValue(), i.get(1).intValue()));
        int id = MysticForgeCatalogParser.recipeIdFor(r.path("forgeId").intValue());
        JsonNode y = r.get("yield");
        if (y != null) {
            return Recipe.forgeWithExpectedYield(id, r.path("outputItemId").intValue(),
                    new ExpectedYield(new BigDecimal(y.path("mean").textValue()), y.path("min").intValue(),
                            y.path("max").intValue(), meanSource(y), y.has("amounts") ? amounts(y.get("amounts")) : List.of()),
                    ingredients);
        }
        if (RANDOM_ITEM.equals(r.path("outputKind").textValue())) {
            List<Integer> outputs = new ArrayList<>();
            for (JsonNode o : r.path("outputs")) outputs.add(o.path("itemId").intValue());
            return Recipe.forgeRandomItem(id, r.path("outputItemId").intValue(), r.path("outputCount").intValue(), outputs, ingredients);
        }
        if (UNKNOWN_QUANTITY.equals(r.path("outputKind").textValue())) {
            return Recipe.forgeUnknownQuantity(id, r.path("outputItemId").intValue(), r.path("outputCount").intValue(), ingredients);
        }
        return new Recipe(id, r.path("outputItemId").intValue(), r.path("outputCount").intValue(), 0, "", ingredients,
                List.of(), RecipeSource.MYSTIC_FORGE);
    }
}
