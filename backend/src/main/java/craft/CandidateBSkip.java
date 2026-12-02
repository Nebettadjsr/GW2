package craft;

import java.util.Locale;

/**
 * Mode of the candidate (b) skip rule (DOMAIN_SPEC.md section 22): {@code off} always runs (b); {@code shadow}
 * runs (b) and only counts where the rule would have skipped it; {@code on} does not run (b) where the rule holds.
 */
public enum CandidateBSkip {
    OFF, SHADOW, ON;

    /** Parses the configuration value; an unknown value is refused rather than guessed. */
    public static CandidateBSkip parse(String value) {
        if (value == null || value.isBlank()) return SHADOW;
        return switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "off" -> OFF;
            case "shadow" -> SHADOW;
            case "on" -> ON;
            default -> throw new IllegalArgumentException(
                    "crafting.planner.candidate-b-skip must be off, shadow or on, got: " + value);
        };
    }
}
