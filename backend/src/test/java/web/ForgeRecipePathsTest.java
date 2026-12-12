package web;

import craft.CategoryRequirement;
import craft.Ingredient;
import craft.Recipe;
import craft.RecipeSource;
import org.junit.jupiter.api.Test;
import repo.ItemRepository.ItemInfo;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Path labels per Forge tile (STORY-CRAFT-453): what differs in the output first, then the differing ingredients. */
class ForgeRecipePathsTest {
    private static final Map<Integer, ItemInfo> ITEMS = new HashMap<>();

    private static Recipe recipe(int id, int output, int... ingredientIds) {
        return recipe(id, output, List.of(), ingredientIds);
    }

    private static Recipe recipe(int id, int output, List<CategoryRequirement> categories, int... ingredientIds) {
        var ingredients = java.util.Arrays.stream(ingredientIds).mapToObj(i -> new Ingredient(i, 1)).toList();
        return new Recipe(id, output, 1, 0, "", ingredients, List.of(), RecipeSource.MYSTIC_FORGE).withCategories(categories);
    }

    private static ItemInfo item(int id, String name, String type, String rarity, String weight, Integer level, List<String> stats) {
        return new ItemInfo(id, name, null, 0, type, null, rarity, weight, null, level, stats);
    }

    private static Map<Integer, ForgeRecipePaths.PathLabel> pathLabels(List<Recipe> recipes, Map<Integer, ItemInfo> items,
                                                                       Function<Recipe, String> page) {
        var tiles = ForgeRecipePaths.tiles(recipes, r -> "one tile");
        return ForgeRecipePaths.labels(tiles, ForgeRecipePaths.differences(tiles), items, page);
    }

    private static Map<Integer, String> labels(List<Recipe> recipes, Map<Integer, ItemInfo> items, Function<Recipe, String> page) {
        Map<Integer, String> out = new java.util.LinkedHashMap<>();
        pathLabels(recipes, items, page).forEach((id, path) -> out.put(id, path.label()));
        return out;
    }

    private static Map<Integer, String> labels(List<Recipe> recipes, Map<Integer, ItemInfo> items) {
        return labels(recipes, items, r -> null);
    }

    private static Map<Integer, ItemInfo> items(ItemInfo... infos) {
        Map<Integer, ItemInfo> map = new HashMap<>();
        for (ItemInfo info : infos) map.put(info.itemId, info);
        map.put(1, item(1, "Vicious Claw", "CraftingMaterial", null, null, null, null));
        return map;
    }

    @Test
    void weightClassLeadsTheLabelWhenOutputsDifferInWeight() {
        var items = items(item(10, "Zephyrite Gloves", "Armor", "Exotic", "Heavy", null, null),
                item(11, "Zephyrite Gloves", "Armor", "Exotic", "Light", null, null));
        var out = labels(List.of(recipe(-1, 10, 1), recipe(-2, 11, 2)), items);
        assertEquals("Heavy · Vicious Claw", out.get(-1));
        assertEquals("Light · unknown item", out.get(-2));
    }

    @Test
    void rarityIsLeftToTheFrontendPrefixButStillCountsAsDistinguishing() {
        var items = items(item(10, "Triforge Pendant", "Trinket", "Exotic", null, 80, null),
                item(11, "Triforge Pendant", "Trinket", "Ascended", null, 80, null));
        var out = labels(List.of(recipe(-1, 10), recipe(-2, 11)), items);
        assertNull(out.get(-1), "rarity text is the frontend's; no weight, level, stat or Variant prefix is added");
        assertNull(out.get(-2));
    }

    @Test
    void itemLevelLeadsWhenWeightAndRarityDoNotTellOutputsApart() {
        var items = items(item(10, "Satchel", "Consumable", "Rare", null, 35, null), item(11, "Satchel", "Consumable", "Rare", null, 60, null));
        var out = labels(List.of(recipe(-1, 10, 1), recipe(-2, 11, 1)), items);
        assertEquals("Level 35", out.get(-1));
        assertEquals("Level 60", out.get(-2));
    }

    @Test
    void levelFromThePageTitleIsUsedWhenTheItemLevelDoesNotDecide() {
        var items = items(item(10, "Satchel", "Consumable", "Rare", null, 0, null), item(11, "Satchel", "Consumable", "Rare", null, 0, null));
        Map<Integer, String> pages = Map.of(-1, "Satchel (level 35)", -2, "Satchel (level 70)");
        var out = labels(List.of(recipe(-1, 10), recipe(-2, 11)), items, r -> pages.get(r.recipeId));
        assertEquals("Level 35", out.get(-1));
        assertEquals("Level 70", out.get(-2));
    }

    @Test
    void statNamesLeadWhenOnlyTheAttributesDiffer() {
        var items = items(item(10, "Chak Infusion", "UpgradeComponent", "Exotic", null, 0, List.of("Precision", "Healing")),
                item(11, "Chak Infusion", "UpgradeComponent", "Exotic", null, 0, List.of("Power", "CritDamage")));
        var out = labels(List.of(recipe(-1, 10, 1), recipe(-2, 11, 1)), items);
        assertEquals("Precision/Healing Power", out.get(-1));
        assertEquals("Power/Ferocity", out.get(-2));
    }

    @Test
    void variantLettersByItemIdAreTheLastResortAndOnlyWhenIngredientsDoNotTellPathsApart() {
        var items = items(item(10, "Thing", "Gizmo", "Rare", null, 0, null), item(11, "Thing", "Gizmo", "Rare", null, 0, null));
        var same = labels(List.of(recipe(-1, 10, 1), recipe(-2, 11, 1)), items);
        assertEquals("Variant A", same.get(-1));
        assertEquals("Variant B", same.get(-2));
        var apart = labels(List.of(recipe(-1, 10, 1), recipe(-2, 11, 2)), items(item(10, "Thing", "Gizmo", "Rare", null, 0, null),
                item(11, "Thing", "Gizmo", "Rare", null, 0, null), item(2, "Other Ore", "CraftingMaterial", null, null, null, null)));
        assertEquals("Vicious Claw", apart.get(-1));
        assertEquals("Other Ore", apart.get(-2));
    }

    @Test
    void sameOutputFamilyKeepsTodaysIngredientLabels() {
        var items = items(item(10, "Boots", "Armor", "Exotic", "Heavy", null, null), item(2, "Other Ore", "CraftingMaterial", null, null, null, null));
        var out = labels(List.of(recipe(-1, 10, 1), recipe(-2, 10, 2)), items);
        assertEquals("Vicious Claw", out.get(-1));
        assertEquals("Other Ore", out.get(-2));
    }

    @Test
    void aStatChangeIsLabelledFromTheSameNameIngredient() {
        var items = items(item(10, "Chak Infusion", "UpgradeComponent", "Exotic", null, 0, List.of("Precision")),
                item(11, "Chak Infusion", "UpgradeComponent", "Exotic", null, 0, List.of("Power")));
        var change = recipe(-1, 10, List.of(new CategoryRequirement("Chak Infusion", 1, "Chak Infusion", CategoryRequirement.SAME_NAME)), 1);
        var out = labels(List.of(change, recipe(-2, 11, 1)), items);
        assertEquals("Precision · from Chak Infusion", out.get(-1));
        assertEquals("Power", out.get(-2));
        assertFalse(out.get(-1).startsWith("Chak Infusion"), "the tile name is not repeated except in the from clause");
    }

    @Test
    void aSameNameItemIngredientIsAlsoAFromClause() {
        var items = items(item(10, "Ring", "Trinket", "Exotic", null, 0, null), item(11, "Ring", "Trinket", "Exotic", null, 0, null));
        var out = labels(List.of(recipe(-1, 10, 11), recipe(-2, 11, 1)), items);
        assertEquals("from Ring", out.get(-1));
    }

    @Test
    void aTileWithOneRecipeHasNoLabel() {
        var items = items(item(10, "Boots", "Armor", "Exotic", "Heavy", null, null));
        assertEquals(Map.of(), labels(List.of(recipe(-1, 10, 1)), items));
    }

    @Test
    void tilesMirrorTheFrontendItemGroup() {
        var thing = item(10, "Thing", "Gizmo", null, null, null, null);
        assertEquals(ForgeRecipePaths.tileKey("OTHER", thing, 10), ForgeRecipePaths.tileKey("OTHER", item(11, "Thing", "Gizmo", null, null, null, null), 11));
        assertNotEquals(ForgeRecipePaths.tileKey("OTHER", thing, 10),
                ForgeRecipePaths.tileKey("OTHER", item(11, "Thing", "Other", null, null, null, null), 11), "another type is another tile");
        assertNotEquals(ForgeRecipePaths.tileKey("ARMOR", thing, 10), ForgeRecipePaths.tileKey("ARMOR", thing, 11), "only Other groups by name");
    }

    private static Recipe counted(int id, int[][] ingredients) {
        var list = java.util.Arrays.stream(ingredients).map(i -> new Ingredient(i[0], i[1])).toList();
        return new Recipe(id, 10, 1, 0, "", list, List.of(), RecipeSource.MYSTIC_FORGE);
    }

    private static Map<Integer, ItemInfo> gemstoneItems() {
        return items(item(10, "Gemstone", "Gizmo", null, null, null, null), item(19721, "Glob of Ectoplasm", "CraftingMaterial", null, null, null, null),
                item(24277, "Pile of Crystalline Dust", "CraftingMaterial", null, null, null, null),
                item(20, "Crest of the Assassin", "CraftingMaterial", null, null, null, null),
                item(21, "Agate Orb", "CraftingMaterial", null, null, null, null));
    }

    @Test
    void constantVaryingCountsAreLeftOutAndShortNamesApply() {
        var out = labels(List.of(counted(-1, new int[][] {{19721, 5}, {20, 75}}), counted(-2, new int[][] {{19721, 5}, {21, 75}}),
                counted(-3, new int[][] {{24277, 1}, {20, 9}}), counted(-4, new int[][] {{24277, 1}, {21, 9}})), gemstoneItems());
        assertEquals("5 Ectos + Crest of the Assassin", out.get(-1));
        assertEquals("5 Ectos + Agate Orb", out.get(-2));
        assertEquals("Crystalline Dust + Crest of the Assassin", out.get(-3));
        assertEquals("Crystalline Dust + Agate Orb", out.get(-4));
    }

    @Test
    void varyingCountsThatDifferAreKept() {
        // Ecto ingredient counts differ (75 vs 50) so they stay; the dust group's 9 is constant so it goes.
        var out = labels(List.of(counted(-1, new int[][] {{19721, 5}, {20, 75}}), counted(-2, new int[][] {{19721, 5}, {21, 50}}),
                counted(-3, new int[][] {{24277, 1}, {20, 9}}), counted(-4, new int[][] {{24277, 1}, {21, 9}})), gemstoneItems());
        assertEquals("5 Ectos + 75 × Crest of the Assassin", out.get(-1));
        assertEquals("5 Ectos + 50 × Agate Orb", out.get(-2));
        assertEquals("Crystalline Dust + Crest of the Assassin", out.get(-3));
        assertEquals("Crystalline Dust + Agate Orb", out.get(-4));
    }

    @Test
    void aGroupOfOneKeepsItsCountAndLabelsStayUnique() {
        var out = labels(List.of(counted(-1, new int[][] {{19721, 5}, {20, 75}}), counted(-2, new int[][] {{19721, 5}, {21, 75}}),
                counted(-3, new int[][] {{24277, 1}, {20, 9}})), gemstoneItems());
        assertEquals("Crystalline Dust + 9 × Crest of the…", out.get(-3));
        assertEquals(3, new java.util.HashSet<>(out.values()).size());
    }

    private static Recipe counts(int id, int output, int[][] ingredients) {
        var list = java.util.Arrays.stream(ingredients).map(i -> new Ingredient(i[0], i[1])).toList();
        return new Recipe(id, output, 1, 0, "", list, List.of(), RecipeSource.MYSTIC_FORGE);
    }

    @Test
    void wikiTitleSuffixesTellRurikRingsApartWithoutIds() {
        var items = items(item(79460, "Rurik's Engagement Ring", "Trinket", "Ascended", null, 80, null),
                item(79477, "Rurik's Engagement Ring", "Trinket", "Ascended", null, 80, null),
                item(79587, "Rurik's Engagement Ring", "Trinket", "Ascended", null, 80, null));
        Map<Integer, String> pages = Map.of(-1, "Rurik's Engagement Ring (Attuned and infused)", -2, "Rurik's Engagement Ring (Attuned)",
                -3, "Rurik's Engagement Ring (Infused)");
        var out = labels(List.of(recipe(-1, 79460, 1), recipe(-2, 79477, 1), recipe(-3, 79587, 1)), items, r -> pages.get(r.recipeId));
        assertEquals("Attuned and infused", out.get(-1));
        assertEquals("Attuned", out.get(-2));
        assertEquals("Infused", out.get(-3));
    }

    @Test
    void aSatchelPairWithOneLevelSuffixAndOneUntitledSheetGetsTwoLabels() {
        var items = items(item(9960, "Mighty Embroidered Coat (Light)", "Consumable", "Rare", null, 0, null),
                item(9962, "Mighty Embroidered Coat (Light)", "Consumable", "Rare", null, 0, null));
        Map<Integer, String> pages = Map.of(-1, "Mighty Embroidered Coat (Light) (level 5)", -2, "Mighty Embroidered Coat (Light)");
        var out = labels(List.of(recipe(-1, 9960, 1), recipe(-2, 9962, 1)), items, r -> pages.get(r.recipeId));
        assertEquals("Level 5", out.get(-1));
        assertNull(out.get(-2), "the output without a suffix gets no prefix");
        var same = labels(List.of(recipe(-1, 9960, 1), recipe(-2, 9962, 1)), items, r -> "Mighty Embroidered Coat (Light)");
        assertEquals("Variant A", same.get(-1), "a suffix that is part of the name does not count");
    }

    @Test
    void duplicateRecipeSheetsStayTwoPathsWithTwoLabels() {
        var items = items(item(10159, "Sheet", "Consumable", "Rare", null, 0, null), item(10161, "Sheet", "Consumable", "Rare", null, 0, null));
        var out = labels(List.of(recipe(-1, 10159, 1), recipe(-2, 10161, 1)), items);
        assertEquals(2, out.size());
        assertEquals(2, new java.util.HashSet<>(out.values()).size());
        assertTrue(out.values().stream().noneMatch(label -> label.matches(".*Item \\d.*")), out.toString());
    }

    @Test
    void variantLettersFollowAscendingOutputItemId() {
        var items = items(item(30, "Cap", "Gizmo", "Rare", null, 0, null), item(20, "Cap", "Gizmo", "Rare", null, 0, null));
        var out = labels(List.of(recipe(-1, 30, 1), recipe(-2, 20, 1)), items);
        assertEquals("Variant B", out.get(-1));
        assertEquals("Variant A", out.get(-2));
    }

    @Test
    void onlyTheTwoLargestDifferingIngredientsAreShownAndTheTitleKeepsAll() {
        var items = items(item(10, "Gemstone", "Gizmo", null, null, null, null), item(20, "Crest", "CraftingMaterial", null, null, null, null),
                item(21, "Agate", "CraftingMaterial", null, null, null, null), item(22, "Opal", "CraftingMaterial", null, null, null, null),
                item(23, "Jade", "CraftingMaterial", null, null, null, null),
                item(24, "Onyx", "CraftingMaterial", null, null, null, null), item(25, "Ruby", "CraftingMaterial", null, null, null, null));
        var out = pathLabels(List.of(counts(-1, 10, new int[][] {{20, 5}, {21, 7}, {22, 6}}), counts(-2, 10, new int[][] {{23, 1}, {24, 2}, {25, 3}})), items,
                r -> null);
        assertEquals("7 × Agate + 6 × Opal +1 more", out.get(-1).label());
        assertEquals("5 × Crest + 7 × Agate + 6 × Opal", out.get(-1).title());
    }

    @Test
    void aLongLabelIsCutAtAWordBoundaryWithAnEllipsisAndTheTitleKeepsTheText() {
        var items = items(item(10, "Gemstone", "Gizmo", null, null, null, null),
                item(20, "Extraordinarily Long Ingredient Name", "CraftingMaterial", null, null, null, null),
                item(21, "Another", "CraftingMaterial", null, null, null, null));
        var out = pathLabels(List.of(recipe(-1, 10, 20), recipe(-2, 10, 21)), items, r -> null);
        assertEquals("Extraordinarily Long Ingredient Name", out.get(-1).label(), "36 characters stay");
        var longer = items(item(10, "Gemstone", "Gizmo", null, null, null, null),
                item(20, "Extraordinarily Long Ingredient Name Indeed", "CraftingMaterial", null, null, null, null),
                item(21, "Another", "CraftingMaterial", null, null, null, null));
        var cut = pathLabels(List.of(recipe(-1, 10, 20), recipe(-2, 10, 21)), longer, r -> null);
        assertEquals("Extraordinarily Long Ingredient Name…", cut.get(-1).label());
        assertEquals("Extraordinarily Long Ingredient Name Indeed", cut.get(-1).title());
    }

    @Test
    void aTileWhoseLabelsAreOnlyDistinctPastCharacter40KeepsItsUncutLabels() {
        var items = items(item(10, "Gemstone", "Gizmo", null, null, null, null),
                item(20, "Extraordinarily Long Ingredient Name Alpha", "CraftingMaterial", null, null, null, null),
                item(21, "Extraordinarily Long Ingredient Name Beta", "CraftingMaterial", null, null, null, null));
        var out = pathLabels(List.of(recipe(-1, 10, 20), recipe(-2, 10, 21)), items, r -> null);
        assertEquals("Extraordinarily Long Ingredient Name Alpha", out.get(-1).label());
        assertEquals("Extraordinarily Long Ingredient Name Beta", out.get(-2).label());
    }

    @Test
    void aTileWithAnExistingEqualPairStillKeepsPathsDistinctThatOnlyDifferPastCharacter40() {
        var items = items(item(10, "Gemstone", "Gizmo", null, null, null, null),
                item(20, "Extraordinarily Long Ingredient Name Alpha", "CraftingMaterial", null, null, null, null),
                item(21, "Extraordinarily Long Ingredient Name Beta", "CraftingMaterial", null, null, null, null),
                item(22, "Same", "CraftingMaterial", null, null, null, null));
        var out = pathLabels(List.of(recipe(-1, 10, 20), recipe(-2, 10, 21), recipe(-3, 10, 22), recipe(-4, 10, 22)), items, r -> null);
        assertEquals("Extraordinarily Long Ingredient Name Alpha", out.get(-1).label());
        assertEquals("Extraordinarily Long Ingredient Name Beta", out.get(-2).label());
        assertEquals(out.get(-3).label(), out.get(-4).label(), "the pre-existing pair stays");
    }
}
