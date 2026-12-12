package application;

/**
 * Cleans player-written feedback text on the server. The result is stored and returned as plain text and
 * never interpreted: control characters (except a line feed where allowed), bidi overrides/isolates and
 * zero-width characters are removed, lone surrogates (which PostgreSQL cannot store) are dropped, and
 * the result is trimmed.
 */
final class FeedbackText {
    private FeedbackText() {}

    static String clean(String raw, boolean keepNewlines) {
        if (raw == null) return "";
        StringBuilder out = new StringBuilder(raw.length());
        raw.codePoints().forEach(cp -> {
            if (cp == '\n') {
                out.append(keepNewlines ? '\n' : ' ');
            } else if (!removed(cp)) {
                out.appendCodePoint(cp);
            }
        });
        return out.toString().strip();
    }

    static int length(String cleaned) {
        return cleaned.codePointCount(0, cleaned.length());
    }

    static String truncate(String cleaned, int maxCodePoints) {
        if (length(cleaned) <= maxCodePoints) return cleaned;
        return cleaned.substring(0, cleaned.offsetByCodePoints(0, maxCodePoints)).strip();
    }

    private static boolean removed(int cp) {
        return Character.getType(cp) == Character.CONTROL
                || Character.isSurrogate((char) cp) && cp <= 0xFFFF
                || cp == 0x200B || cp == 0x200C || cp == 0x200D || cp == 0x2060 || cp == 0xFEFF
                || cp == 0x200E || cp == 0x200F || cp == 0x061C
                || cp >= 0x202A && cp <= 0x202E || cp >= 0x2066 && cp <= 0x2069;
    }
}
