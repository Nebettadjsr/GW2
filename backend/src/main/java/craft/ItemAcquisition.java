package craft;

import java.util.List;

/**
 * One way to obtain an item, captured from the GW2 Wiki into the Mystic Forge catalogue ({@code items[id].acquisition}).
 * Display only: it never changes a quantity, cost, total or shopping line.
 *
 * @param kind {@link #KINDS}: VENDOR, CRAFTING, ACHIEVEMENT or OTHER
 * @param note hand-verified origin text of an OTHER entry (verified-acquisition.json), null when absent
 * @param discontinued true when the item can no longer be obtained
 */
public record ItemAcquisition(String kind, String name, String link, String icon, Source category,
                              List<Requirement> requirements, Source prerequisite, List<Cost> cost,
                              List<Discipline> disciplines, Integer level, String note, boolean discontinued) {

    public static final java.util.Set<String> KINDS = java.util.Set.of("VENDOR", "CRAFTING", "ACHIEVEMENT", "OTHER");

    /** A named wiki page (achievement category or prerequisite). */
    public record Source(String name, String link, String icon) { }

    /** A required item; {@code itemId} is null when the wiki names no game id. */
    public record Requirement(Integer itemId, String name, int count, String link, String icon) { }

    /** A price component such as Karma or coins. */
    public record Cost(int count, String name, String link, String icon) { }

    /** A crafting discipline that can make the item. */
    public record Discipline(String name, String icon) { }

    public ItemAcquisition {
        requirements = List.copyOf(requirements);
        cost = List.copyOf(cost);
        disciplines = List.copyOf(disciplines);
    }
}
