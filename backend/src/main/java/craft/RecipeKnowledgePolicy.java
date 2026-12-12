package craft;

/**
 * Recipe-known policy for the Crafting Profit path (DOMAIN_SPEC.md sections 6, 34, 35; DQ-010). For
 * Profit, normal Guild Wars 2 recipe unlocks are treated as account-wide: once any character unlocks
 * a recipe, every character on the account is considered to know it. Discovery is different: since
 * the owner decision of 2026-12-03 it counts a recipe as known per selected character (account unlock,
 * that character's unlock or AutoLearned), so a recipe known only by another character stays a
 * Discovery candidate (DOMAIN_SPEC.md sections 29 and 34). This class expresses that "is this recipe known" decision as a pure
 * function of unlock facts supplied by persistence (ARCHITECTURE.md section 7's mapping
 * boundary) - it has no JDBC/SQL/repository/transport dependency (ARCHITECTURE.md section 2).
 *
 * Ownership is independent of whether the selected character is currently eligible to craft or
 * discover the recipe (crafting discipline, minimum rating, discoverability flags); callers apply
 * those checks separately from this policy (STORY-DOM-019).
 */
public final class RecipeKnowledgePolicy {

    private RecipeKnowledgePolicy() {}

    /**
     * True if the recipe is known account-wide: unlocked via the account's own unlock record, or
     * via any character's unlock record. Used by the Profit load path; Discovery decides per
     * selected character instead (DOMAIN_SPEC.md sections 29 and 34).
     */
    public static boolean isKnownAccountWide(boolean unlockedForAccount, boolean unlockedByAnyCharacter) {
        return unlockedForAccount || unlockedByAnyCharacter;
    }
}
