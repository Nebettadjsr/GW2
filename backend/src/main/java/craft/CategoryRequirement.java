package craft;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * A Mystic Forge ingredient that names a kind of item instead of one item (for example "Ascended scepter"): any owned
 * item matching {@link CategoryRules} counts. Never priced and never bought.
 */
public record CategoryRequirement(String name, int count, String wikiPage) {
    public CategoryRequirement {
        if (name == null || name.isBlank() || count <= 0 || wikiPage == null || wikiPage.isBlank()) {
            throw new IllegalArgumentException("a category ingredient has a name, a positive count and a wiki page");
        }
    }

    public String wikiUrl() {
        return "https://wiki.guildwars2.com/wiki/" + URLEncoder.encode(wikiPage.replace(' ', '_'), StandardCharsets.UTF_8);
    }
}
