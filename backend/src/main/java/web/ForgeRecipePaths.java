package web;

import craft.Ingredient;
import craft.Recipe;
import repo.ItemRepository;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Display names for alternative recipes of one Forge tile: what differs in the output, then the ingredients that differ. */
final class ForgeRecipePaths {
    private static final Pattern PAGE_LEVEL = Pattern.compile("\\(level (\\d+)\\)");
    private static final Map<String, String> STAT_NAMES = Map.of("CritDamage", "Ferocity", "ConditionDamage", "Condition Damage",
            "Healing", "Healing Power", "BoonDuration", "Concentration", "ConditionDuration", "Expertise");

    /** The owner's list of display short names for path labels (2026-12-11), by item id; add no other names. */
    private static final Map<Integer, String> SHORT_NAMES = Map.of(19721, "Ectos", 24277, "Crystalline Dust");

    private ForgeRecipePaths() { }

    /**
     * The tile key the frontend uses to group rows into one browse entry; mirrors {@code itemGroup} in
     * frontend/src/forge/useMysticForge.ts: Other recipes with a name and a type share a tile, every other row is its own output.
     */
    static String tileKey(String category, ItemRepository.ItemInfo output, int outputItemId) {
        return "OTHER".equals(category) && output != null && output.name != null && !output.name.isEmpty() && output.type != null
                && !output.type.isEmpty() ? "other|" + output.type + "|" + output.name : "item:" + outputItemId;
    }

    static List<List<Recipe>> tiles(List<Recipe> recipes, Function<Recipe, String> tileKey) {
        Map<String, List<Recipe>> tiles = new LinkedHashMap<>();
        recipes.forEach(recipe -> tiles.computeIfAbsent(tileKey.apply(recipe), ignored -> new ArrayList<>()).add(recipe));
        return List.copyOf(tiles.values());
    }

    /** For each recipe of a tile with two or more recipes, its ingredients that not every other recipe of the tile has. */
    static Map<Integer, List<Ingredient>> differences(List<List<Recipe>> tiles) {
        Map<Integer, List<Ingredient>> result = new LinkedHashMap<>();
        for (var tile : tiles) {
            if (tile.size() < 2) continue;
            for (var recipe : tile) {
                result.put(recipe.recipeId, recipe.ingredients.stream().filter(ingredient -> tile.stream().anyMatch(
                        other -> other.ingredients.stream().noneMatch(candidate -> candidate.itemId == ingredient.itemId
                                && candidate.count == ingredient.count))).toList());
            }
        }
        return result;
    }

    /** A recipe's path label (at most {@link #MAX_LABEL} characters) and its full text before shortening. */
    record PathLabel(String label, String title) { }

    private static final int MAX_LABEL = 40;
    private static final int MAX_SHOWN_INGREDIENTS = 2;
    private static final Pattern LAST_PARENTHESES = Pattern.compile("\\(([^()]*)\\)\\s*$");
    private static final Pattern TRAILING_SEPARATOR = Pattern.compile("\\s*[·+]$");

    /**
     * The path label of every recipe in a tile of two or more recipes (a single-recipe tile has none). Different outputs
     * start with the first of weight class, rarity (the frontend prefixes it, so no text), item level, stat names that
     * tells all outputs apart, else (when the ingredients alone do not) the wiki title suffix, else "Variant A", "Variant B"
     * by output item id; then " · ", the differing ingredients (the two with the largest counts and "+n more" when that keeps
     * the labels apart), and "from name" for a same-name ingredient (a stat change). The label is cut to 40 characters; the
     * title is the same text with all differing ingredients and no cut.
     * A tile is not cut or shortened when that lowers its number of distinct labels (distinct beats short).
     */
    static Map<Integer, PathLabel> labels(List<List<Recipe>> tiles, Map<Integer, List<Ingredient>> differences,
                                          Map<Integer, ItemRepository.ItemInfo> items, Function<Recipe, String> pageTitle) {
        Map<Integer, PathLabel> result = new LinkedHashMap<>();
        for (var tile : tiles) {
            if (tile.size() < 2) continue;
            Map<Integer, Set<Integer>> hidden = hiddenCounts(tile, differences);
            Map<Integer, String> full = ingredientLabels(tile, differences, items, hidden, Integer.MAX_VALUE);
            Map<Integer, String> plainFull = ingredientLabels(tile, differences, items, Map.of(), Integer.MAX_VALUE);
            if (!isAsGoodAs(full, plainFull)) {
                hidden = Map.of();
                full = plainFull;
            }
            Map<Integer, String> shortened = ingredientLabels(tile, differences, items, hidden, MAX_SHOWN_INGREDIENTS);
            shortened = shorterOf(shortened, full);
            if (!isAsGoodAs(shortened, full)) shortened = full;
            Map<Integer, String> prefixes = outputPrefixes(tile, items, pageTitle);
            if (prefixes == null) {
                boolean apart = full.values().stream().noneMatch(java.util.Objects::isNull)
                        && new HashSet<>(full.values()).size() == tile.size();
                prefixes = apart ? noPrefixes(tile) : titleSuffixes(tile, items, pageTitle);
                if (prefixes == null) prefixes = variants(tile);
            }
            Map<Integer, PathLabel> tileLabels = new LinkedHashMap<>();
            Map<Integer, String> uncut = new LinkedHashMap<>();
            for (var recipe : tile) {
                String prefix = prefixes.get(recipe.outputItemId);
                String title = join(prefix, full.get(recipe.recipeId));
                String shownLabel = title == null ? null : join(prefix, shortened.get(recipe.recipeId));
                uncut.put(recipe.recipeId, shownLabel);
                tileLabels.put(recipe.recipeId, new PathLabel(cut(shownLabel), title));
            }
            if (cutMakesLabelsEqual(uncut)) uncut.forEach((id, text) -> tileLabels.put(id, new PathLabel(text, tileLabels.get(id).title())));
            result.putAll(tileLabels);
        }
        return result;
    }

    /** True when the cut lowers the number of distinct labels, that is, creates a new equal pair (distinct beats short). */
    private static boolean cutMakesLabelsEqual(Map<Integer, String> uncut) {
        List<String> texts = uncut.values().stream().filter(java.util.Objects::nonNull).toList();
        return new HashSet<>(texts.stream().map(ForgeRecipePaths::cut).toList()).size() < new HashSet<>(texts).size();
    }

    private static String join(String prefix, String ingredients) {
        return prefix == null || prefix.isEmpty() ? ingredients : ingredients == null ? prefix : prefix + " · " + ingredients;
    }

    /** Per recipe the shortened text, unless it is not shorter than the full one ("+n more" can be longer than one name). */
    private static Map<Integer, String> shorterOf(Map<Integer, String> shortened, Map<Integer, String> full) {
        Map<Integer, String> result = new LinkedHashMap<>();
        full.forEach((id, text) -> result.put(id, text != null && shortened.get(id).length() < text.length() ? shortened.get(id) : text));
        return result;
    }

    /** Cuts a label over 40 characters at a word boundary and ends it with "…". */
    private static String cut(String label) {
        if (label == null || label.length() <= MAX_LABEL) return label;
        int space = label.lastIndexOf(' ', MAX_LABEL - 2);
        String head = label.substring(0, space > 0 ? space : MAX_LABEL - 1);
        return TRAILING_SEPARATOR.matcher(head).replaceFirst("") + "…";
    }

    private static Map<Integer, String> noPrefixes(List<Recipe> tile) {
        Map<Integer, String> prefixes = new LinkedHashMap<>();
        tile.forEach(recipe -> prefixes.put(recipe.outputItemId, ""));
        return prefixes;
    }

    /**
     * The suffix of the wiki page title ("(Attuned)", "(level 5)") per output, or null when the suffixes do not tell the outputs
     * apart. A suffix counts when the title is longer than the item name and the suffix is not part of the name; one output may
     * have none (empty prefix).
     */
    private static Map<Integer, String> titleSuffixes(List<Recipe> tile, Map<Integer, ItemRepository.ItemInfo> items,
                                                      Function<Recipe, String> pageTitle) {
        Map<Integer, String> prefixes = new LinkedHashMap<>();
        for (var recipe : tile) {
            if (prefixes.containsKey(recipe.outputItemId)) continue;
            String title = pageTitle.apply(recipe);
            var item = items.get(recipe.outputItemId);
            String name = item == null ? null : item.name;
            Matcher suffix = title == null ? null : LAST_PARENTHESES.matcher(title.trim());
            String text = suffix != null && name != null && title.trim().length() > name.length() && suffix.find()
                    && !name.contains(suffix.group(1)) ? suffix.group(1).trim() : "";
            Matcher level = PAGE_LEVEL.matcher("(" + text + ")");
            prefixes.put(recipe.outputItemId, text.isEmpty() ? "" : level.matches() ? "Level " + level.group(1)
                    : Character.toUpperCase(text.charAt(0)) + text.substring(1));
        }
        long withoutSuffix = prefixes.values().stream().filter(String::isEmpty).count();
        return withoutSuffix <= 1 && new HashSet<>(prefixes.values()).size() == prefixes.size() ? prefixes : null;
    }

    /** "Variant A", "Variant B", ... by ascending output item id; all recipes of one output share a letter. */
    private static Map<Integer, String> variants(List<Recipe> tile) {
        Map<Integer, String> prefixes = new LinkedHashMap<>();
        List<Integer> ids = tile.stream().map(recipe -> recipe.outputItemId).distinct().sorted().toList();
        for (int index = 0; index < ids.size(); index++) {
            StringBuilder letters = new StringBuilder();
            for (int rest = index; rest >= 0; rest = rest / 26 - 1) letters.insert(0, (char) ('A' + rest % 26));
            prefixes.put(ids.get(index), "Variant " + letters);
        }
        return prefixes;
    }

    private static Map<Integer, String> ingredientLabels(List<Recipe> tile, Map<Integer, List<Ingredient>> differences,
                                                         Map<Integer, ItemRepository.ItemInfo> items, Map<Integer, Set<Integer>> hidden, int shown) {
        Map<Integer, String> result = new LinkedHashMap<>();
        for (var recipe : tile) {
            result.put(recipe.recipeId, ingredientLabel(recipe, differences.get(recipe.recipeId), items,
                    hidden.getOrDefault(recipe.recipeId, Set.of()), shown));
        }
        return result;
    }

    /** True when {@code labels} has no new null and no new equal pair: as many distinct labels as {@code reference}. */
    private static boolean isAsGoodAs(Map<Integer, String> labels, Map<Integer, String> reference) {
        return (reference.containsValue(null) || !labels.containsValue(null)) && distinct(labels) >= distinct(reference);
    }

    private static long distinct(Map<Integer, String> labels) {
        return labels.values().stream().filter(java.util.Objects::nonNull).distinct().count();
    }

    /**
     * Per recipe, the items whose count the label leaves out. An entry is shared when its (item, count) pair is in the
     * differences of two or more recipes of the tile, else varying. Recipes with the same shared entries form a base group;
     * in a group of two or more whose varying entries all have one count, that count does not tell the paths apart.
     */
    private static Map<Integer, Set<Integer>> hiddenCounts(List<Recipe> tile, Map<Integer, List<Ingredient>> differences) {
        Map<List<Integer>, Integer> occurrences = new java.util.HashMap<>();
        for (var recipe : tile) {
            differences.get(recipe.recipeId).forEach(entry -> occurrences.merge(List.of(entry.itemId, entry.count), 1, Integer::sum));
        }
        Map<Set<List<Integer>>, List<Recipe>> groups = new LinkedHashMap<>();
        for (var recipe : tile) {
            Set<List<Integer>> shared = differences.get(recipe.recipeId).stream().map(entry -> List.of(entry.itemId, entry.count))
                    .filter(pair -> occurrences.get(pair) >= 2).collect(Collectors.toSet());
            groups.computeIfAbsent(shared, ignored -> new ArrayList<>()).add(recipe);
        }
        Map<Integer, Set<Integer>> hidden = new LinkedHashMap<>();
        for (var group : groups.entrySet()) {
            if (group.getValue().size() < 2) continue;
            Function<Recipe, List<Ingredient>> varying = recipe -> differences.get(recipe.recipeId).stream()
                    .filter(entry -> occurrences.get(List.of(entry.itemId, entry.count)) < 2).toList();
            if (group.getValue().stream().flatMap(recipe -> varying.apply(recipe).stream()).mapToInt(entry -> entry.count)
                    .distinct().count() != 1) continue;
            for (var recipe : group.getValue()) {
                hidden.put(recipe.recipeId, varying.apply(recipe).stream().map(entry -> entry.itemId).collect(Collectors.toSet()));
            }
        }
        return hidden;
    }

    /** Prefix per output item id, or null when two outputs have no distinguishing field. An empty prefix is no text. */
    private static Map<Integer, String> outputPrefixes(List<Recipe> tile, Map<Integer, ItemRepository.ItemInfo> items,
                                                       Function<Recipe, String> pageTitle) {
        Map<Integer, Recipe> outputs = new LinkedHashMap<>();
        tile.forEach(recipe -> outputs.putIfAbsent(recipe.outputItemId, recipe));
        if (outputs.size() < 2) return Map.of();
        Function<Recipe, ItemRepository.ItemInfo> item = recipe -> items.get(recipe.outputItemId);
        List<Rule> rules = List.of(
                new Rule(recipe -> field(item.apply(recipe), it -> it.weightClass), true),
                new Rule(recipe -> field(item.apply(recipe), it -> it.rarity), false),
                new Rule(recipe -> field(item.apply(recipe), it -> it.level == null ? null : "Level " + it.level), true),
                new Rule(recipe -> {
                    Matcher level = PAGE_LEVEL.matcher(String.valueOf(pageTitle.apply(recipe)));
                    return level.find() ? "Level " + level.group(1) : null;
                }, true),
                new Rule(recipe -> field(item.apply(recipe), it -> it.stats == null || it.stats.isEmpty() ? null
                        : it.stats.stream().map(stat -> STAT_NAMES.getOrDefault(stat, stat)).collect(Collectors.joining("/"))), true));
        for (var rule : rules) {
            Map<Integer, String> values = new LinkedHashMap<>();
            outputs.forEach((id, recipe) -> values.put(id, rule.value().apply(recipe)));
            if (!values.containsValue(null) && new HashSet<>(values.values()).size() == outputs.size()) {
                if (!rule.shown()) values.replaceAll((id, value) -> "");
                return values;
            }
        }
        return null;
    }

    /** One way to tell outputs apart; {@code shown} is false when the frontend already shows the value (rarity). */
    private record Rule(Function<Recipe, String> value, boolean shown) { }

    private static String field(ItemRepository.ItemInfo item, Function<ItemRepository.ItemInfo, String> read) {
        return item == null ? null : read.apply(item);
    }

    private static String ingredientLabel(Recipe recipe, List<Ingredient> ingredients, Map<Integer, ItemRepository.ItemInfo> items,
                                         Set<Integer> hiddenCounts, int shown) {
        String text = ingredients == null || ingredients.isEmpty() ? null
                : label(ingredients, items, recipe.outputItemId, hiddenCounts, shown);
        String from = recipe.categories.stream().filter(craft.CategoryRequirement::isSameName).map(category -> "from " + category.name())
                .collect(Collectors.joining(" + "));
        if (from.isEmpty()) return text;
        return text == null ? from : text + " + " + from;
    }

    static String label(List<Ingredient> ingredients, Map<Integer, ItemRepository.ItemInfo> items, int outputItemId) {
        return label(ingredients, items, outputItemId, Set.of(), Integer.MAX_VALUE);
    }

    /**
     * As above; the count of an ingredient in {@code hiddenCounts} (item ids) is left out, and short names replace long ones.
     * With more than {@code shown} ingredients, the {@code shown} with the largest counts (ties by order, kept in order) are
     * named and the rest read "+n more".
     */
    static String label(List<Ingredient> ingredients, Map<Integer, ItemRepository.ItemInfo> items, int outputItemId,
                        Set<Integer> hiddenCounts, int shown) {
        if (ingredients == null || ingredients.isEmpty()) return null;
        var equipment = ingredients.stream().map(ingredient -> items.get(ingredient.itemId))
                .filter(item -> item != null && ("Trinket".equals(item.type) || "Back".equals(item.type))).toList();
        var output = items.get(outputItemId);
        if (equipment.size() == 1 && equipment.getFirst().name != null && output != null
                && !equipment.getFirst().name.equals(output.name)) return "From " + equipment.getFirst().name;
        List<Ingredient> kept = ingredients;
        if (ingredients.size() > shown) {
            var largest = ingredients.stream().sorted(java.util.Comparator.comparingInt((Ingredient i) -> i.count).reversed())
                    .limit(shown).collect(Collectors.toSet());
            kept = ingredients.stream().filter(largest::contains).toList();
        }
        String text = kept.stream().map(ingredient -> {
            var item = items.get(ingredient.itemId);
            String name = item == null || item.name == null ? "unknown item" : item.name;
            if (output != null && name.equals(output.name)) return "from " + name;
            if (item != null && "Trinket".equals(item.type) && item.subtype != null) name += " (" + item.subtype + ")";
            if (item != null && "Armor".equals(item.type) && item.weightClass != null) name += " (" + item.weightClass + ")";
            String shortName = SHORT_NAMES.get(ingredient.itemId);
            if (shortName != null) name = shortName;
            if (ingredient.count == 1 || hiddenCounts.contains(ingredient.itemId)) return name;
            return ingredient.count + (shortName != null ? " " : " × ") + name;
        }).collect(Collectors.joining(" + "));
        return kept.size() == ingredients.size() ? text : text + " +" + (ingredients.size() - kept.size()) + " more";
    }
}
