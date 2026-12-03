package model;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Which character's saved builds an account was last shown (STORY-CHAR-432). The build-tab refresh takes
 * no request field, so the read records the shown character here and the refresh publishes that one
 * character first. It is only an ordering hint: it never selects data, never grants anything and a
 * missing or outdated name just means the roster order is used.
 */
public final class BuildTabsFocus {
    private static final int MAX_ACCOUNTS = 1024;
    private static final Map<AccountScope, String> SHOWN = new ConcurrentHashMap<>();

    private BuildTabsFocus() {}

    public static void shown(AccountScope scope, String characterName) {
        if (scope == null || characterName == null || characterName.isBlank()) return;
        if (SHOWN.size() >= MAX_ACCOUNTS && !SHOWN.containsKey(scope)) SHOWN.clear();
        SHOWN.put(scope, characterName);
    }

    public static Optional<String> of(AccountScope scope) {
        return Optional.ofNullable(SHOWN.get(scope));
    }

    /** Test support: forget every hint. */
    public static void clear() {
        SHOWN.clear();
    }
}
