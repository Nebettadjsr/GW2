package craft;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Category ingredients ("Ascended scepter"): matching rules and planning (STORY-CRAFT-435). */
class CategoryIngredientTest {

    private static final int OUTPUT = 30000, ORE = 3000;
    private static CategoryRules.ItemFacts facts(int id, String type, String subtype, String rarity, int vendor) {
        return new CategoryRules.ItemFacts(id, null, type, subtype, rarity, vendor);
    }

    private static final CategoryRules.ItemFacts ASCENDED_SCEPTER = facts(500, "Weapon", "Scepter", "Ascended", 50);
    private static final CategoryRules.ItemFacts CHEAPER_ASCENDED_SCEPTER = facts(503, "Weapon", "Scepter", "Ascended", 10);
    private static final CategoryRules.ItemFacts EXOTIC_SCEPTER = facts(501, "Weapon", "Scepter", "Exotic", 1);
    private static final CategoryRules.ItemFacts ASCENDED_FOCUS = facts(502, "Weapon", "Focus", "Ascended", 1);
    private static final CategoryRules.ItemFacts RELIC = facts(600, "Relic", null, "Exotic", 1);

    @Test
    void weaponCategoryMatchesOnlyTheRarityAndWeaponType() {
        assertTrue(CategoryRules.matches("Ascended scepter", ASCENDED_SCEPTER));
        assertFalse(CategoryRules.matches("Ascended scepter", EXOTIC_SCEPTER));
        assertFalse(CategoryRules.matches("Ascended scepter", ASCENDED_FOCUS));
        assertTrue(CategoryRules.matches("Exotic scepter", EXOTIC_SCEPTER));
        assertTrue(CategoryRules.matches("Ascended longbow", facts(1, "Weapon", "LongBow", "Ascended", 0)));
        assertTrue(CategoryRules.matches("Ascended shortbow", facts(1, "Weapon", "ShortBow", "Ascended", 0)));
        assertFalse(CategoryRules.matches("Ascended scepter", facts(1, "Armor", "Scepter", "Ascended", 0)));
    }

    @Test
    void relicMatchesARelicOnly() {
        assertTrue(CategoryRules.matches("Relic", RELIC));
        assertFalse(CategoryRules.matches("Relic", ASCENDED_SCEPTER));
    }

    @Test
    void charmAndSymbolMatchExactlyTheirThreeIds() {
        for (int id : List.of(89103, 89258, 89216)) {
            assertTrue(CategoryRules.matches("Charm (ingredient)", facts(id, "CraftingMaterial", null, "Exotic", 0)));
            assertFalse(CategoryRules.matches("Symbol (ingredient)", facts(id, "CraftingMaterial", null, "Exotic", 0)));
        }
        for (int id : List.of(89098, 89141, 89182)) {
            assertTrue(CategoryRules.matches("Symbol (ingredient)", facts(id, "CraftingMaterial", null, "Exotic", 0)));
        }
        assertFalse(CategoryRules.matches("Charm (ingredient)", facts(89098, "CraftingMaterial", null, "Exotic", 0)));
        assertFalse(CategoryRules.matches("Charm (ingredient)", facts(89104, "CraftingMaterial", null, "Exotic", 0)));
    }

    private static final CategoryRequirement CHAK = new CategoryRequirement("Chak Infusion", 1, "Chak Infusion", "SAME_NAME");

    @Test
    void sameNameRuleMatchesEveryItemWithTheExactNameOnly() {
        var one = new CategoryRules.ItemFacts(86251, "Chak Infusion", "UpgradeComponent", null, "Exotic", 1);
        var two = new CategoryRules.ItemFacts(81825, "Chak Infusion", "UpgradeComponent", null, "Exotic", 1);
        var kit = new CategoryRules.ItemFacts(1, "Chak Infusion Kit", "UpgradeComponent", null, "Exotic", 1);
        var lower = new CategoryRules.ItemFacts(2, "chak infusion", "UpgradeComponent", null, "Exotic", 1);
        assertTrue(CategoryRules.matches(CHAK, one));
        assertTrue(CategoryRules.matches(CHAK, two));
        assertFalse(CategoryRules.matches(CHAK, kit));
        assertFalse(CategoryRules.matches(CHAK, lower), "case-sensitive");
        assertEquals(List.of(81825, 86251), CategoryRules.candidates(CHAK, List.of(one, two, kit, lower), -1));
    }

    @Test
    void aStatChangeConsumesAnOwnedInfusionOfAnotherStatButNeverItsOwnOutput() {
        var target = new CategoryRules.ItemFacts(OUTPUT, "Chak Infusion", "UpgradeComponent", null, "Exotic", 1);
        var other = new CategoryRules.ItemFacts(86251, "Chak Infusion", "UpgradeComponent", null, "Exotic", 5);
        var recipe = new Recipe(-8, OUTPUT, 1, 0, "", List.of(new Ingredient(ORE, 2)), List.of(), RecipeSource.MYSTIC_FORGE)
                .withCategories(List.of(CHAK));
        var statChange = new ForgeProjectPlanner(List.of(recipe));
        var context = new ForgeProjectPlanner.Context(List.of(), null, null, Map.of(OUTPUT, target, 86251, other));
        var project = statChange.plan(recipe, 1, false,
                ForgeProjectPlanner.Inventory.shared(Map.of(OUTPUT, 1L, 86251, 1L, ORE, 2L)), context, null,
                Map.of(ORE, new PriceQuote(1, 5)), USE_OWN);
        assertEquals(List.of(new ForgeProjectPlanner.ConsumedItem(86251, 1)), project.categories().getFirst().consumed());
        assertEquals(0, project.categories().getFirst().missing());
    }

    @Test
    void unknownNamesAreNotRules() {
        assertFalse(CategoryRules.isKnown("Ascended banana"));
        assertFalse(CategoryRules.isKnown("Fine"));
        assertTrue(CategoryRules.isKnown("Exotic greatsword"));
    }

    @Test
    void candidatesAreOrderedByVendorValueThenItemIdAndNeverTheOutput() {
        List<CategoryRules.ItemFacts> all = List.of(ASCENDED_SCEPTER, CHEAPER_ASCENDED_SCEPTER, EXOTIC_SCEPTER,
                facts(499, "Weapon", "Scepter", "Ascended", 10));
        assertEquals(List.of(499, 503, 500), CategoryRules.candidates(new CategoryRequirement("Ascended scepter", 1, "Ascended scepter"), all, -1));
        assertEquals(List.of(503, 500), CategoryRules.candidates(new CategoryRequirement("Ascended scepter", 1, "Ascended scepter"), all, 499));
    }

    @Test
    void randomItemRecipeMayConsumeItsOwnOutputCharmButAFixedRecipeNeverItsOutput() {
        List<CategoryRules.ItemFacts> charms = List.of(facts(89103, "CraftingMaterial", null, "Exotic", 0),
                facts(89258, "CraftingMaterial", null, "Exotic", 0), facts(89216, "CraftingMaterial", null, "Exotic", 0));
        Recipe random = Recipe.forgeRandomItem(-1, 89103, 1, List.of(89103, 89258, 89216), List.of(new Ingredient(ORE, 1)));
        Recipe fixed = new Recipe(-2, 89103, 1, 0, "", List.of(new Ingredient(ORE, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        assertEquals(List.of(89103, 89216, 89258), CategoryRules.candidates(new CategoryRequirement("Charm (ingredient)", 1, "Charm"), charms, random));
        assertEquals(List.of(89216, 89258), CategoryRules.candidates(new CategoryRequirement("Charm (ingredient)", 1, "Charm"), charms, fixed));
    }

    // ---- planning ----

    private final Recipe antonina = new Recipe(-7, OUTPUT, 1, 0, "", List.of(new Ingredient(ORE, 2)), List.of(),
            RecipeSource.MYSTIC_FORGE).withCategories(List.of(new CategoryRequirement("Ascended scepter", 1, "Ascended scepter")));
    private final ForgeProjectPlanner planner = new ForgeProjectPlanner(List.of(antonina));

    private static final ForgeSettings USE_OWN = new ForgeSettings(ForgeSettings.DEFAULT.priceMode(), true,
            false, ForgeSettings.DEFAULT.daily(), ForgeSettings.DEFAULT.promotions(), ForgeSettings.DEFAULT.reduce());

    private ForgeProjectPlanner.Project plan(Map<Integer, Long> owned, ForgeSettings settings) {
        Map<Integer, CategoryRules.ItemFacts> known = new HashMap<>();
        for (var f : List.of(ASCENDED_SCEPTER, CHEAPER_ASCENDED_SCEPTER, EXOTIC_SCEPTER, ASCENDED_FOCUS)) known.put(f.itemId(), f);
        var context = new ForgeProjectPlanner.Context(List.of(), null, null, known);
        return planner.plan(antonina, 1, false, ForgeProjectPlanner.Inventory.shared(owned), context, null,
                Map.of(ORE, new PriceQuote(1, 5)), settings);
    }

    @Test
    void anOwnedMatchingItemIsConsumedAndListedAsOwned() {
        var project = plan(Map.of(500, 1L, 501, 1L, 502, 1L, ORE, 2L), USE_OWN);
        var line = project.categories().getFirst();
        assertEquals("Ascended scepter", line.name());
        assertEquals(1, line.needed());
        assertEquals(1, line.owned());
        assertEquals(0, line.missing());
        assertEquals("https://wiki.guildwars2.com/wiki/Ascended_scepter", line.wikiUrl());
        assertEquals(List.of(new ForgeProjectPlanner.ConsumedItem(500, 1)), line.consumed(), "only the ascended scepter is consumed");
        var owned = project.items().stream().filter(i -> i.itemId() == 500).findFirst().orElseThrow();
        assertEquals(1, owned.fromOwned());
        assertEquals(0, owned.missing());
        assertTrue(project.items().stream().noneMatch(i -> i.itemId() == 501 || i.itemId() == 502));
    }

    @Test
    void aCharacterCarryingOnlyAMatchingItemIsTheForgeAssignee() {
        var inventory = new ForgeProjectPlanner.Inventory(Map.of(ORE, 2), Map.of(), Map.of("Aria", Map.of(500, 1)));
        var context = new ForgeProjectPlanner.Context(List.of(), null, null, Map.of(500, ASCENDED_SCEPTER));
        var project = planner.plan(antonina, 1, false, inventory, context, null,
                Map.of(ORE, new PriceQuote(1, 5)), USE_OWN);
        assertEquals(1, project.categories().getFirst().owned(), "the carried soulbound scepter is usable by its carrier");
        assertEquals(0, project.categories().getFirst().missing());
    }

    @Test
    void theLowestVendorValueIsConsumedFirst() {
        var project = plan(Map.of(500, 1L, 503, 1L, ORE, 2L), USE_OWN);
        assertEquals(List.of(new ForgeProjectPlanner.ConsumedItem(503, 1)), project.categories().getFirst().consumed());
    }

    @Test
    void withNothingOwnedTheLineStaysUnpricedAndIsNeverBought() {
        var project = plan(Map.of(ORE, 2L), USE_OWN);
        var line = project.categories().getFirst();
        assertEquals(1, line.missing());
        assertEquals(0, line.owned());
        assertTrue(project.items().stream().allMatch(i -> i.itemId() == ORE || i.itemId() == OUTPUT), "no item line for the category");
        assertEquals(0, project.knownCopper(), "nothing is bought for the category");
        assertTrue(project.economics().conditional());
        assertNull(project.economics().marginCopper());
    }

    @Test
    void withUseOwnOffNothingIsConsumed() {
        var line = plan(Map.of(500, 1L, ORE, 2L), ForgeSettings.DEFAULT).categories().getFirst();
        assertEquals(1, line.missing());
        assertTrue(line.consumed().isEmpty());
    }

    @Test
    void aCategoryRecipeIsNeverAProducerInsideAnotherProject() {
        var other = new Recipe(-8, 40000, 1, 0, "", List.of(new Ingredient(OUTPUT, 1)), List.of(), RecipeSource.MYSTIC_FORGE);
        var both = new ForgeProjectPlanner(List.of(antonina, other));
        var project = both.plan(other, 1, true, ForgeProjectPlanner.Inventory.shared(Map.of()), ForgeProjectPlanner.Context.NONE,
                null, Map.of());
        assertTrue(project.categories().isEmpty());
        assertEquals(1, project.steps().size(), "the output of a category recipe is acquired, not crafted");
    }

    @Test
    void readinessCountsTheCategoryIngredient() {
        var known = Map.of(500, ASCENDED_SCEPTER);
        var context = new ForgeProjectPlanner.Context(List.of(), null, null, known);
        var withScepter = planner.materialProgress(antonina, 1, ForgeProjectPlanner.Inventory.shared(Map.of(500, 1L, ORE, 2L)), context, null);
        var without = planner.materialProgress(antonina, 1, ForgeProjectPlanner.Inventory.shared(Map.of(ORE, 2L)), context, null);
        assertEquals(100, withScepter.percent());
        assertEquals(50, without.percent());
    }
}
