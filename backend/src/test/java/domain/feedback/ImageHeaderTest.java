package domain.feedback;

import org.junit.jupiter.api.Test;

import support.FeedbackImages;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImageHeaderTest {
    static byte[] webp(String fourcc, int... after) {
        byte[] b = new byte[40];
        System.arraycopy("RIFF".getBytes(), 0, b, 0, 4);
        System.arraycopy("WEBP".getBytes(), 0, b, 8, 4);
        System.arraycopy(fourcc.getBytes(), 0, b, 12, 4);
        for (int i = 0; i < after.length; i++) b[20 + i] = (byte) after[i];
        return b;
    }

    @Test
    void readsPngJpegAndWebpSizesFromTheHeaderOnly() {
        assertEquals(new ImageHeader("image/png", 1, 1), ImageHeader.parse(FeedbackImages.PNG).orElseThrow());
        assertEquals(new ImageHeader("image/jpeg", 1, 1), ImageHeader.parse(FeedbackImages.JPEG).orElseThrow());
        assertEquals(new ImageHeader("image/webp", 1, 1), ImageHeader.parse(FeedbackImages.WEBP).orElseThrow());
    }

    @Test
    void readsTheThreeWebpVariants() {
        // VP8 (lossy): start code at 23, 14-bit sizes at 26 and 28 (1920 x 1080)
        byte[] lossy = webp("VP8 ", 0, 0, 0, 0x9D, 0x01, 0x2A, 0x80, 0x07, 0x38, 0x04);
        assertEquals(new ImageHeader("image/webp", 1920, 1080), ImageHeader.parse(lossy).orElseThrow());
        // VP8L: 0x2F then (w-1) 14 bits, (h-1) 14 bits: 4000 x 3000
        int bits = (4000 - 1) | (3000 - 1) << 14;
        byte[] lossless = webp("VP8L", 0x2F, bits & 0xFF, bits >> 8 & 0xFF, bits >> 16 & 0xFF, bits >>> 24);
        assertEquals(new ImageHeader("image/webp", 4000, 3000), ImageHeader.parse(lossless).orElseThrow());
        // VP8X: 24-bit (w-1) at 24 and (h-1) at 27: 5120 x 1440
        byte[] extended = webp("VP8X", 0, 0, 0, 0, 0xFF, 0x13, 0x00, 0x9F, 0x05, 0x00);
        assertEquals(new ImageHeader("image/webp", 5120, 1440), ImageHeader.parse(extended).orElseThrow());
    }

    @Test
    void walksJpegSegmentsToTheFirstFrameMarker() {
        // SOI, APP0 (length 4), SOF2 (progressive) 640 x 480, one component (complete segment)
        byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 4, 0, 0,
                (byte) 0xFF, (byte) 0xC2, 0, 11, 8, 0x01, (byte) 0xE0, 0x02, (byte) 0x80, 1, 1, 0x11, 0};
        assertEquals(new ImageHeader("image/jpeg", 640, 480), ImageHeader.parse(jpeg).orElseThrow());
    }

    @Test
    void rejectsOtherTypesAndTruncatedOrBrokenData() {
        assertTrue(ImageHeader.parse("<html></html>".getBytes()).isEmpty());
        assertTrue(ImageHeader.parse("<svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes()).isEmpty());
        assertTrue(ImageHeader.parse("GIF89a\u0001\u0000\u0001\u0000".getBytes()).isEmpty());
        assertTrue(ImageHeader.parse(new byte[0]).isEmpty());
        assertTrue(ImageHeader.parse(java.util.Arrays.copyOf(FeedbackImages.PNG, 20)).isEmpty());
        assertTrue(ImageHeader.parse(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 4}).isEmpty());
        // recognised but incomplete: dimensions are present, the rest of the header is not
        assertTrue(ImageHeader.parse(java.util.Arrays.copyOf(FeedbackImages.PNG, 24)).isEmpty());
        assertTrue(ImageHeader.parse(java.util.Arrays.copyOf(FeedbackImages.PNG, 32)).isEmpty());
        assertTrue(ImageHeader.parse(java.util.Arrays.copyOf(FeedbackImages.PNG, 33)).isPresent());
        for (int cut = 2; cut < FeedbackImages.JPEG.length; cut++) {
            byte[] truncated = java.util.Arrays.copyOf(FeedbackImages.JPEG, cut);
            ImageHeader.parse(truncated).ifPresent(h -> assertEquals(1, h.width()));
        }
        assertTrue(ImageHeader.parse(webp("VP8Z")).isEmpty());
        assertTrue(ImageHeader.parse(null).isEmpty());
    }

    @Test
    void appliesTheSideAndAreaLimits() {
        assertTrue(new ImageHeader("image/png", 3840, 2160).dimensionsAllowed());
        assertTrue(new ImageHeader("image/png", 5120, 1440).dimensionsAllowed());
        assertFalse(new ImageHeader("image/png", 5121, 100).dimensionsAllowed());
        assertFalse(new ImageHeader("image/png", 5120, 3200).dimensionsAllowed());
        assertFalse(new ImageHeader("image/png", 10000, 10000).dimensionsAllowed());
    }
}
