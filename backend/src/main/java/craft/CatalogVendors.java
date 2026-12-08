package craft;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Coin-only vendor prices the Mystic Forge catalogue lists (the owner's rule: no Trading Post price, the first vendor's
 * coin price counts). Forge projects only; items in {@link VendorAcquisitions} keep their verified facts.
 */
public final class CatalogVendors {

    /** Synthetic recipe ids {@code -(ID_BASE + itemId)}: disjoint from {@link VendorAcquisitions#ID_BASE} and the Forge range. */
    public static final int ID_BASE = 1_200_000_000;

    private static final String WIKI = "https://wiki.guildwars2.com/wiki/";

    /** The first coin-only vendor of an item; {@code link} is that vendor's page, or the item page when {@code various}. */
    public record Offer(int itemId, int copper, String vendor, String link, boolean various) {

        public Recipe recipe() {
            return Recipe.vendor(-(ID_BASE + itemId), itemId, 1, List.of(), copper);
        }

        public String merchantText() {
            String who = various ? "Various vendors" : vendor;
            return who + ": " + copper + " copper each. " + link;
        }
    }

    private CatalogVendors() { }

    /** An offer per catalogue item that has a coin-only VENDOR entry and is not a verified vendor fact, by item id. */
    public static Map<Integer, Offer> offers(MysticForgeCatalog catalog) {
        java.util.Set<Integer> verified = new java.util.HashSet<>();
        VendorAcquisitions.forgeProjectRecipes().forEach(r -> verified.add(r.outputItemId));
        Map<Integer, Offer> out = new LinkedHashMap<>();
        catalog.acquisitions().forEach((itemId, entries) -> {
            if (verified.contains(itemId)) return;
            List<ItemAcquisition> vendors = entries.stream().filter(e -> "VENDOR".equals(e.kind())).toList();
            for (ItemAcquisition v : vendors) {
                long copper = coinCopper(v.cost());
                if (copper <= 0 || copper > Integer.MAX_VALUE) continue;
                var item = catalog.items().get(itemId);
                boolean various = vendors.size() > 1;
                String link = various ? itemWiki(item == null ? null : item.name()) : v.link();
                if (link == null) return;
                out.put(itemId, new Offer(itemId, (int) copper, v.name(), link, various));
                return;
            }
        });
        return out;
    }

    /** Copper value of a cost made only of Copper/Silver/Gold coins; 0 when empty or any other currency is part of it. */
    static long coinCopper(List<ItemAcquisition.Cost> cost) {
        long total = 0;
        for (ItemAcquisition.Cost c : cost) {
            long unit = switch (c.name()) {
                case "Copper coin" -> 1L;
                case "Silver coin" -> 100L;
                case "Gold coin" -> 10_000L;
                default -> 0L;
            };
            if (unit == 0) return 0;
            total += c.count() * unit;
        }
        return total;
    }

    /** Stable text of every catalogue vendor offer for calculation-input/cache identity. */
    public static String fingerprint(MysticForgeCatalog catalog) {
        StringBuilder sb = new StringBuilder("catalog-vendor-v1");
        offers(catalog).values().forEach(o -> sb.append('|').append(o.itemId()).append('c').append(o.copper())
                .append(o.various() ? 'v' : 'o').append(o.link()));
        return sb.toString();
    }

    private static String itemWiki(String name) {
        return name == null || name.isBlank() ? null : WIKI + URLEncoder.encode(name.replace(' ', '_'), StandardCharsets.UTF_8);
    }
}
