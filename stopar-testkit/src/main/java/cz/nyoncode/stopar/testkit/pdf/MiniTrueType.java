package cz.nyoncode.stopar.testkit.pdf;

import java.io.ByteArrayOutputStream;
import java.util.Map;
import java.util.TreeMap;

/**
 * A TrueType "font" with nothing but a cmap table (format 4, platform 3 encoding 1). Enough for a
 * reader that maps glyph ids back to characters; no renderer would draw it.
 */
final class MiniTrueType {

    private MiniTrueType() {
    }

    /** @param characterToGlyph BMP characters and their glyph ids */
    static byte[] withCmap(Map<Integer, Integer> characterToGlyph) {
        TreeMap<Integer, Integer> sorted = new TreeMap<>(characterToGlyph);
        int segments = sorted.size() + 1;
        ByteArrayOutputStream sub = new ByteArrayOutputStream();
        u16(sub, 4);
        u16(sub, 16 + segments * 8);
        u16(sub, 0);
        u16(sub, segments * 2);
        u16(sub, 2);
        u16(sub, 0);
        u16(sub, 0);
        for (int c : sorted.keySet()) {
            u16(sub, c);
        }
        u16(sub, 0xFFFF);
        u16(sub, 0);
        for (int c : sorted.keySet()) {
            u16(sub, c);
        }
        u16(sub, 0xFFFF);
        for (Map.Entry<Integer, Integer> entry : sorted.entrySet()) {
            u16(sub, (entry.getValue() - entry.getKey()) & 0xFFFF);
        }
        u16(sub, 1);
        for (int i = 0; i < segments; i++) {
            u16(sub, 0);
        }
        byte[] subtable = sub.toByteArray();

        ByteArrayOutputStream font = new ByteArrayOutputStream();
        u32(font, 0x00010000);
        u16(font, 1);
        u16(font, 16);
        u16(font, 0);
        u16(font, 0);
        font.write('c');
        font.write('m');
        font.write('a');
        font.write('p');
        u32(font, 0);
        u32(font, 28);
        u32(font, 12 + subtable.length);
        // the cmap table: version, one subtable (3,1) right after the header
        u16(font, 0);
        u16(font, 1);
        u16(font, 3);
        u16(font, 1);
        u32(font, 12);
        font.write(subtable, 0, subtable.length);
        return font.toByteArray();
    }

    private static void u16(ByteArrayOutputStream out, int value) {
        out.write(value >> 8);
        out.write(value);
    }

    private static void u32(ByteArrayOutputStream out, int value) {
        u16(out, value >>> 16);
        u16(out, value & 0xFFFF);
    }
}
