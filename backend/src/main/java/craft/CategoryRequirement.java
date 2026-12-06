package craft;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * A Mystic Forge ingredient that names a kind of item instead of one item (for example "Ascended scepter"): any owned
 * item matching {@link CategoryRules} counts. Never priced and never bought.
 */
public record CategoryRequirement(String name, int count, String wikiPage, String rule) {
    /** The rule that matches every item whose cached name equals the requirement's name exactly. */
    public static final String SAME_NAME = "SAME_NAME";

    public CategoryRequirement(String name, int count, String wikiPage) {
        this(name, count, wikiPage, null);
    }

    public CategoryRequirement {
        if (name == null || name.isBlank() || count <= 0 || wikiPage == null || wikiPage.isBlank()) {
            throw new IllegalArgumentException("a category ingredient has a name, a positive count and a wiki page");
        }
        if (rule != null && !SAME_NAME.equals(rule)) {
            throw new IllegalArgumentException("a category ingredient rule is absent or " + SAME_NAME);
        }
    }

    public boolean isSameName() {
        return SAME_NAME.equals(rule);
    }

    public String wikiUrl() {
        return "https://wiki.guildwars2.com/wiki/" + URLEncoder.encode(wikiPage.replace(' ', '_'), StandardCharsets.UTF_8);
    }
}
