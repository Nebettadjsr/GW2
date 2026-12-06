package craft;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Which items a {@link CategoryRequirement} accepts, from cached item metadata ({@code type}, {@code subtype},
 * {@code rarity}) or an explicit id list. A name outside these rules is unknown and is rejected by the loader.
 */
public final class CategoryRules {

    /** The cached metadata the rules read, plus the vendor value that orders consumption. */
    public record ItemFacts(int itemId, String name, String type, String subtype, String rarity, int vendorValue) { }

    /** Wiki weapon names (lower case) to the API weapon subtype. */
    private static final Map<String, String> WEAPONS = Map.ofEntries(
            Map.entry("axe", "Axe"), Map.entry("dagger", "Dagger"), Map.entry("focus", "Focus"),
            Map.entry("greatsword", "Greatsword"), Map.entry("hammer", "Hammer"), Map.entry("harpoon gun", "Speargun"),
            Map.entry("longbow", "LongBow"), Map.entry("mace", "Mace"), Map.entry("pistol", "Pistol"),
            Map.entry("rifle", "Rifle"), Map.entry("scepter", "Scepter"), Map.entry("shield", "Shield"),
            Map.entry("shortbow", "ShortBow"), Map.entry("spear", "Spear"), Map.entry("staff", "Staff"),
            Map.entry("sword", "Sword"), Map.entry("torch", "Torch"), Map.entry("trident", "Trident"),
            Map.entry("warhorn", "Warhorn"));
    private static final Set<String> RARITIES = Set.of("basic", "fine", "masterwork", "rare", "exotic", "ascended", "legendary");

    /**
     * Explicit item ids (GW2 API item ids of the wiki's Charm/Symbol ingredients: Charm of Brilliance 89103, Potence
     * 89258, Skill 89216; Symbol of Control 89098, Enhancement 89141, Pain 89182), as named by the issue.
     */
    private static final Map<String, Set<Integer>> EXPLICIT = Map.of(
            "charm (ingredient)", Set.of(89103, 89258, 89216),
            "symbol (ingredient)", Set.of(89098, 89141, 89182));

    private CategoryRules() { }

    public static boolean isKnown(String name) {
        String key = key(name);
        return EXPLICIT.containsKey(key) || "relic".equals(key) || weapon(key) != null;
    }

    public static boolean matches(CategoryRequirement requirement, ItemFacts item) {
        if (requirement.isSameName()) return requirement.name().equals(item.name());
        return matches(requirement.name(), item);
    }

    public static boolean matches(String name, ItemFacts item) {
        String key = key(name);
        Set<Integer> ids = EXPLICIT.get(key);
        if (ids != null) return ids.contains(item.itemId());
        if ("relic".equals(key)) return "Relic".equalsIgnoreCase(item.type());
        String[] weapon = weapon(key);
        return weapon != null && "Weapon".equalsIgnoreCase(item.type()) && weapon[1].equalsIgnoreCase(item.subtype())
                && weapon[0].equalsIgnoreCase(item.rarity());
    }

    /** Matching items in consumption order: lowest vendor value, then item id; the recipe's own output is never offered. */
    public static List<Integer> candidates(CategoryRequirement requirement, Collection<ItemFacts> items, int excludedItemId) {
        return items.stream().filter(i -> i.itemId() != excludedItemId && matches(requirement, i))
                .sorted(Comparator.comparingInt(ItemFacts::vendorValue).thenComparingInt(ItemFacts::itemId))
                .map(ItemFacts::itemId).toList();
    }

    /** Candidates for a recipe's category ingredient; a random-item recipe may consume any of its own possible outputs. */
    public static List<Integer> candidates(CategoryRequirement requirement, Collection<ItemFacts> items, Recipe recipe) {
        return candidates(requirement, items, recipe.isRandomItem() ? -1 : recipe.outputItemId);
    }

    private static String key(String name) {
        return name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
    }

    /** {rarity, API subtype} of "<rarity> <weapon>", or null. */
    private static String[] weapon(String key) {
        int space = key.indexOf(' ');
        if (space < 0 || !RARITIES.contains(key.substring(0, space))) return null;
        String subtype = WEAPONS.get(key.substring(space + 1));
        return subtype == null ? null : new String[] {key.substring(0, space), subtype};
    }
}
