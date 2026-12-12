package domain.feedback;

import java.util.Optional;

/**
 * The type and pixel size of a screenshot, read from its first bytes only: no decoding, no IO. The type
 * comes from the signature, never from a file name or a declared content type. PNG, JPEG and WebP are
 * the only accepted types; anything else, including truncated data, is {@link Optional#empty()}.
 */
public record ImageHeader(String mediaType, int width, int height) {

    public static final int MAX_SIDE = 5120;
    public static final long MAX_PIXELS = 16_000_000L;

    /** The file extension that belongs to the detected type. */
    public String extension() { return extensionOf(mediaType); }

    public static String extensionOf(String mediaType) {
        return switch (mediaType) {
            case "image/png" -> "png";
            case "image/jpeg" -> "jpg";
            default -> "webp";
        };
    }

    public boolean dimensionsAllowed() {
        return Math.max(width, height) <= MAX_SIDE && (long) width * height <= MAX_PIXELS;
    }

    public static Optional<ImageHeader> parse(byte[] b) {
        if (b == null) return Optional.empty();
        ImageHeader header = null;
        if (startsWith(b, 0, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)) header = png(b);
        else if (startsWith(b, 0, 0xFF, 0xD8, 0xFF)) header = jpeg(b);
        else if (startsWith(b, 0, 'R', 'I', 'F', 'F') && startsWith(b, 8, 'W', 'E', 'B', 'P')) header = webp(b);
        return header == null || header.width < 1 || header.height < 1 ? Optional.empty() : Optional.of(header);
    }

    private static ImageHeader png(byte[] b) {
        if (b.length < 33 || !startsWith(b, 12, 'I', 'H', 'D', 'R')) return null;
        return new ImageHeader("image/png", clamp(u32be(b, 16)), clamp(u32be(b, 20)));
    }

    /** Walks the segments to the first start-of-frame marker (C0-CF except C4, C8 and CC). */
    private static ImageHeader jpeg(byte[] b) {
        int i = 2;
        while (i + 4 <= b.length) {
            if ((b[i] & 0xFF) != 0xFF) return null;
            int marker = b[i + 1] & 0xFF;
            if (marker == 0xFF) { i++; continue; }
            if (marker == 0x01 || marker >= 0xD0 && marker <= 0xD8) { i += 2; continue; }
            if (marker == 0xD9 || marker == 0xDA) return null;
            boolean frame = marker >= 0xC0 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC;
            if (frame) {
                if (i + 2 + u16be(b, i + 2) > b.length || u16be(b, i + 2) < 8) return null;
                return new ImageHeader("image/jpeg", u16be(b, i + 7), u16be(b, i + 5));
            }
            i += 2 + u16be(b, i + 2);
        }
        return null;
    }

    private static ImageHeader webp(byte[] b) {
        if (startsWith(b, 12, 'V', 'P', '8', ' ')) {
            if (b.length < 30 || !startsWith(b, 23, 0x9D, 0x01, 0x2A)) return null;
            return new ImageHeader("image/webp", (b[26] & 0xFF | (b[27] & 0xFF) << 8) & 0x3FFF,
                    (b[28] & 0xFF | (b[29] & 0xFF) << 8) & 0x3FFF);
        }
        if (startsWith(b, 12, 'V', 'P', '8', 'L')) {
            if (b.length < 25 || (b[20] & 0xFF) != 0x2F) return null;
            int bits = b[21] & 0xFF | (b[22] & 0xFF) << 8 | (b[23] & 0xFF) << 16 | (b[24] & 0xFF) << 24;
            return new ImageHeader("image/webp", (bits & 0x3FFF) + 1, ((bits >>> 14) & 0x3FFF) + 1);
        }
        if (startsWith(b, 12, 'V', 'P', '8', 'X')) {
            if (b.length < 30) return null;
            return new ImageHeader("image/webp", u24le(b, 24) + 1, u24le(b, 27) + 1);
        }
        return null;
    }

    private static boolean startsWith(byte[] b, int offset, int... expected) {
        if (b.length < offset + expected.length) return false;
        for (int i = 0; i < expected.length; i++) {
            if ((b[offset + i] & 0xFF) != expected[i]) return false;
        }
        return true;
    }

    private static int u16be(byte[] b, int at) { return (b[at] & 0xFF) << 8 | b[at + 1] & 0xFF; }

    private static int u24le(byte[] b, int at) { return b[at] & 0xFF | (b[at + 1] & 0xFF) << 8 | (b[at + 2] & 0xFF) << 16; }

    private static long u32be(byte[] b, int at) {
        return (long) u16be(b, at) << 16 | u16be(b, at + 2);
    }

    private static int clamp(long value) { return (int) Math.min(value, Integer.MAX_VALUE); }
}
