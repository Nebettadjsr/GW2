package parser;

import com.fasterxml.jackson.databind.JsonNode;

public final class ItemParser {
    private ItemParser() {}

    public record ItemRow(
            int itemId,
            String name,
            String type,
            String rarity,
            Integer vendorValue,   // null when vendor_value is absent
            String iconUrl,        // null when the item has no icon
            Boolean noMysticForge, // null when flags are missing or malformed
            String subtype,        // details.type of a Weapon/Armor/... (e.g. LongBow, Coat); null when absent
            Boolean accountBound   // AccountBound or SoulbindOnAcquire flag: cannot be sold on the Trading Post; null when flags are unknown
    ) {
        public ItemRow(int itemId, String name, String type, String rarity, Integer vendorValue, String iconUrl) {
            this(itemId, name, type, rarity, vendorValue, iconUrl, null, null, null);
        }

        public ItemRow(int itemId, String name, String type, String rarity, Integer vendorValue, String iconUrl,
                       Boolean noMysticForge) {
            this(itemId, name, type, rarity, vendorValue, iconUrl, noMysticForge, null, null);
        }
    }

    public static ItemRow parse(JsonNode it) {
        if (it == null || it.isNull()) return null;

        int itemId = it.path("id").asInt(0);
        if (itemId <= 0) return null;

        String name   = it.hasNonNull("name")   ? it.get("name").asText()   : null;
        String type   = it.hasNonNull("type")   ? it.get("type").asText()   : null;
        String rarity = it.hasNonNull("rarity") ? it.get("rarity").asText() : null;

        Integer vendorValue = it.hasNonNull("vendor_value") ? it.get("vendor_value").asInt() : null;

        String iconUrl = it.hasNonNull("icon") ? it.get("icon").asText() : null;

        JsonNode details = it.get("details");
        String subtype = details != null && details.hasNonNull("type") && details.get("type").isTextual()
                ? details.get("type").asText() : null;
        return new ItemRow(itemId, name, type, rarity, vendorValue, iconUrl, noMysticForge(it.get("flags")), subtype,
                accountBound(it.get("flags")));
    }

    private static Boolean noMysticForge(JsonNode flags) {
        if (flags == null || !flags.isArray()) return null;
        boolean excluded = false;
        for (JsonNode flag : flags) {
            if (!flag.isTextual()) return null;
            if ("NoMysticForge".equals(flag.asText())) excluded = true;
        }
        return excluded;
    }

    /** True when the item cannot be listed on the Trading Post (not NoSell, which is a different rule); null when flags are unknown. */
    private static Boolean accountBound(JsonNode flags) {
        if (flags == null || !flags.isArray()) return null;
        boolean bound = false;
        for (JsonNode flag : flags) {
            if (!flag.isTextual()) return null;
            if ("AccountBound".equals(flag.asText()) || "SoulbindOnAcquire".equals(flag.asText())) bound = true;
        }
        return bound;
    }
}
