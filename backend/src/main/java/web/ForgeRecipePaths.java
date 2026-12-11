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

    /**
     * The path label of every recipe in a tile of two or more recipes (a single-recipe tile has none). Different outputs
     * start with the first of weight class, rarity (the frontend prefixes it, so no text), item level, stat names that
     * tells all outputs apart, else "Item id" when the ingredients alone do not; then " · ", the differing ingredients,
     * and "from name" for a same-name ingredient (a stat change).
     */
    static Map<Integer, String> labels(List<List<Recipe>> tiles, Map<Integer, List<Ingredient>> differences,
                                       Map<Integer, ItemRepository.ItemInfo> items, Function<Recipe, String> pageTitle) {
        Map<Integer, String> result = new LinkedHashMap<>();
        for (var tile : tiles) {
            if (tile.size() < 2) continue;
            Map<Integer, String> ingredientLabels = ingredientLabels(tile, differences, items, hiddenCounts(tile, differences));
            Map<Integer, String> plainLabels = ingredientLabels(tile, differences, items, Map.of());
            if (!isAsGoodAs(ingredientLabels, plainLabels)) ingredientLabels = plainLabels;
            Map<Integer, String> prefixes = outputPrefixes(tile, items, pageTitle);
            if (prefixes == null) {
                boolean apart = ingredientLabels.values().stream().noneMatch(java.util.Objects::isNull)
                        && new HashSet<>(ingredientLabels.values()).size() == tile.size();
                prefixes = new LinkedHashMap<>();
                for (var recipe : tile) prefixes.put(recipe.outputItemId, apart ? "" : "Item " + recipe.outputItemId);
            }
            for (var recipe : tile) {
                String prefix = prefixes.get(recipe.outputItemId);
                String ingredients = ingredientLabels.get(recipe.recipeId);
                String label = prefix == null || prefix.isEmpty() ? ingredients
                        : ingredients == null ? prefix : prefix + " · " + ingredients;
                result.put(recipe.recipeId, label);
            }
        }
        return result;
    }

    private static Map<Integer, String> ingredientLabels(List<Recipe> tile, Map<Integer, List<Ingredient>> differences,
                                                         Map<Integer, ItemRepository.ItemInfo> items, Map<Integer, Set<Integer>> hidden) {
        Map<Integer, String> result = new LinkedHashMap<>();
        for (var recipe : tile) {
            result.put(recipe.recipeId, ingredientLabel(recipe, differences.get(recipe.recipeId), items,
                    hidden.getOrDefault(recipe.recipeId, Set.of())));
        }
        return result;
    }

    /** True when {@code labels} has no null and no duplicate that {@code reference} does not have too. */
    private static boolean isAsGoodAs(Map<Integer, String> labels, Map<Integer, String> reference) {
        return (reference.containsValue(null) || !labels.containsValue(null))
                && (new HashSet<>(reference.values()).size() < reference.size() || new HashSet<>(labels.values()).size() == labels.size());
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
                                         Set<Integer> hiddenCounts) {
        String text = ingredients == null || ingredients.isEmpty() ? null : label(ingredients, items, recipe.outputItemId, hiddenCounts);
        String from = recipe.categories.stream().filter(craft.CategoryRequirement::isSameName).map(category -> "from " + category.name())
                .collect(Collectors.joining(" + "));
        if (from.isEmpty()) return text;
        return text == null ? from : text + " + " + from;
    }

    static String label(List<Ingredient> ingredients, Map<Integer, ItemRepository.ItemInfo> items, int outputItemId) {
        return label(ingredients, items, outputItemId, Set.of());
    }

    /** As above; the count of an ingredient in {@code hiddenCounts} (item ids) is left out, and short names replace long ones. */
    static String label(List<Ingredient> ingredients, Map<Integer, ItemRepository.ItemInfo> items, int outputItemId,
                        Set<Integer> hiddenCounts) {
        if (ingredients == null || ingredients.isEmpty()) return null;
        var equipment = ingredients.stream().map(ingredient -> items.get(ingredient.itemId))
                .filter(item -> item != null && ("Trinket".equals(item.type) || "Back".equals(item.type))).toList();
        var output = items.get(outputItemId);
        if (equipment.size() == 1 && equipment.getFirst().name != null && output != null
                && !equipment.getFirst().name.equals(output.name)) return "From " + equipment.getFirst().name;
        return ingredients.stream().map(ingredient -> {
            var item = items.get(ingredient.itemId);
            String name = item == null || item.name == null ? "Item " + ingredient.itemId : item.name;
            if (output != null && name.equals(output.name)) return "from " + name;
            if (item != null && "Trinket".equals(item.type) && item.subtype != null) name += " (" + item.subtype + ")";
            if (item != null && "Armor".equals(item.type) && item.weightClass != null) name += " (" + item.weightClass + ")";
            String shortName = SHORT_NAMES.get(ingredient.itemId);
            if (shortName != null) name = shortName;
            if (ingredient.count == 1 || hiddenCounts.contains(ingredient.itemId)) return name;
            return ingredient.count + (shortName != null ? " " : " × ") + name;
        }).collect(Collectors.joining(" + "));
    }
}
