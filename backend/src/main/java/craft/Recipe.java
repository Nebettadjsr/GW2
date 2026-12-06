package craft;

import java.util.List;

/** Independent crafting-domain recipe (STORY-DOM-017): no persistence/JDBC dependency. */
public class Recipe {
    public final int recipeId;
    public final int outputItemId;
    public final int outputCount;
    public final int minRating;
    public final String disciplinesText; // "Artificer, Tailor, ..."
    public final List<Ingredient> ingredients;
    /** Typed currency requirements per craft (never item ids); empty for item-only recipes. */
    public final List<CurrencyRequirement> currencies;
    /** Where the recipe comes from; ordinary ArenaNet recipes unless explicitly a Mystic Forge recipe. */
    public final RecipeSource source;
    /**
     * Verified variable output, or {@code null} for a fixed output. When present {@link #outputCount} is the
     * guaranteed minimum: planning of nested steps, stock and feasibility use only that guarantee, while the
     * expected value feeds only estimated root economics.
     */
    public final ExpectedYield expectedYield;
    /**
     * A Mystic Forge recipe whose output quantity is random with no known numbers: {@link #outputCount} is only the
     * known minimum, nothing is guaranteed or estimated, and it is never a producer. Has no {@link #expectedYield}.
     */
    public final boolean unknownQuantity;
    /**
     * A Mystic Forge recipe that makes one of several items (in the wiki template's order, {@link #outputItemId}
     * among them); empty otherwise. Nothing is guaranteed or priced and it is never a producer.
     */
    public final List<Integer> possibleOutputs;
    /** Fixed vendor cash (copper) per purchased batch for a {@link RecipeSource#VENDOR} acquisition; otherwise 0. */
    public final int vendorCopper;
    /**
     * Ingredients that name a kind of item (never priced, never bought). Only a Mystic Forge recipe has them, and such
     * a recipe is never a producer inside another project.
     */
    public final List<CategoryRequirement> categories;

    public Recipe(int recipeId, int outputItemId, int outputCount, int minRating, String disciplinesText, List<Ingredient> ingredients) {
        this(recipeId, outputItemId, outputCount, minRating, disciplinesText, ingredients, List.of());
    }

    public Recipe(int recipeId, int outputItemId, int outputCount, int minRating, String disciplinesText,
                  List<Ingredient> ingredients, List<CurrencyRequirement> currencies) {
        this(recipeId, outputItemId, outputCount, minRating, disciplinesText, ingredients, currencies,
                RecipeSource.ORDINARY);
    }

    public Recipe(int recipeId, int outputItemId, int outputCount, int minRating, String disciplinesText,
                  List<Ingredient> ingredients, List<CurrencyRequirement> currencies, RecipeSource source) {
        this(recipeId, outputItemId, outputCount, minRating, disciplinesText, ingredients, currencies, source, null, 0, false, List.of(), List.of());
    }

    /**
     * A verified vendor acquisition (see {@link VendorAcquisitions}): one purchase of {@code batch} units costs the
     * given currency units and/or fixed copper. Never a crafting recipe: it has no ingredients, discipline or unlock.
     */
    public static Recipe vendor(int recipeId, int itemId, int batch, List<CurrencyRequirement> currencies, int copper) {
        if (recipeId >= 0 || batch <= 0 || copper < 0 || (copper == 0 && currencies.isEmpty())) {
            throw new IllegalArgumentException("invalid vendor acquisition");
        }
        return new Recipe(recipeId, itemId, batch, 0, "", List.of(), currencies, RecipeSource.VENDOR, null, copper, false, List.of(), List.of());
    }

    /** A Mystic Forge recipe with a verified variable output; {@code outputCount} becomes the guaranteed minimum. */
    public static Recipe forgeWithExpectedYield(int recipeId, int outputItemId, ExpectedYield yield,
                                                List<Ingredient> ingredients) {
        return new Recipe(recipeId, outputItemId, yield.min(), 0, "", ingredients, List.of(),
                RecipeSource.MYSTIC_FORGE, yield, 0, false, List.of(), List.of());
    }

    /** A Mystic Forge recipe of unknown output quantity; {@code knownMinimum} is the wiki's lower quantity. */
    public static Recipe forgeUnknownQuantity(int recipeId, int outputItemId, int knownMinimum,
                                              List<Ingredient> ingredients) {
        return new Recipe(recipeId, outputItemId, knownMinimum, 0, "", ingredients, List.of(),
                RecipeSource.MYSTIC_FORGE, null, 0, true, List.of(), List.of());
    }

    /** A Mystic Forge recipe that makes one of several items; {@code possibleOutputs} holds at least two distinct ids. */
    public static Recipe forgeRandomItem(int recipeId, int outputItemId, int outputCount, List<Integer> possibleOutputs,
                                         List<Ingredient> ingredients) {
        if (possibleOutputs.size() < 2 || possibleOutputs.stream().distinct().count() != possibleOutputs.size()
                || !possibleOutputs.contains(outputItemId)) {
            throw new IllegalArgumentException("a random item has at least two distinct possible outputs including its output");
        }
        return new Recipe(recipeId, outputItemId, outputCount, 0, "", ingredients, List.of(),
                RecipeSource.MYSTIC_FORGE, null, 0, false, possibleOutputs, List.of());
    }

    /** The same recipe with category ingredients (which an empty list leaves unchanged). */
    public Recipe withCategories(List<CategoryRequirement> categories) {
        return new Recipe(recipeId, outputItemId, outputCount, minRating, disciplinesText, ingredients, currencies, source,
                expectedYield, vendorCopper, unknownQuantity, possibleOutputs, categories);
    }

    public boolean isRandomItem() {
        return !possibleOutputs.isEmpty();
    }

    private Recipe(int recipeId, int outputItemId, int outputCount, int minRating, String disciplinesText,
                  List<Ingredient> ingredients, List<CurrencyRequirement> currencies, RecipeSource source,
                  ExpectedYield expectedYield, int vendorCopper, boolean unknownQuantity,
                  List<Integer> possibleOutputs, List<CategoryRequirement> categories) {
        this.categories = List.copyOf(categories);
        this.vendorCopper = vendorCopper;
        this.possibleOutputs = List.copyOf(possibleOutputs);
        this.unknownQuantity = unknownQuantity;
        if (expectedYield != null && (source != RecipeSource.MYSTIC_FORGE || outputCount != expectedYield.min())) {
            throw new IllegalArgumentException("expected yield is only for Mystic Forge recipes with outputCount == min");
        }
        this.expectedYield = expectedYield;
        this.source = source;
        this.currencies = List.copyOf(currencies);
        this.recipeId = recipeId;
        this.outputItemId = outputItemId;
        this.outputCount = outputCount;
        this.minRating = minRating;
        this.disciplinesText = disciplinesText;
        this.ingredients = ingredients;
    }

    public boolean isMysticForge() {
        return source == RecipeSource.MYSTIC_FORGE;
    }

    public boolean isVendor() {
        return source == RecipeSource.VENDOR;
    }

    public boolean hasExpectedYield() {
        return expectedYield != null;
    }

    /** Units of the output item this recipe itself consumes per craft (a promotion's self-seed). */
    public int selfSeedUnits() {
        int units = 0;
        for (Ingredient i : ingredients) if (i.itemId == outputItemId) units = Math.addExact(units, i.count);
        return units;
    }
}
