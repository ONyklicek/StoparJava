package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.annotation.ThreadSafe;

import java.text.Normalizer;

/**
 * Approximate glyph widths for fonts that come without a /Widths array: the standard 14 fonts,
 * which a viewer is expected to know. Only the spacing between runs of text depends on them, so
 * the printable ASCII widths of Helvetica, Times and Courier are enough; an accented letter takes
 * the width of its base letter and anything else an average.
 */
@ThreadSafe
final class StandardWidths {

    private StandardWidths() {
    }

    /** Helvetica, codes 32–126, in thousandths of the font size. */
    private static final short[] HELVETICA = {
            278, 278, 355, 556, 556, 889, 667, 191, 333, 333, 389, 584, 278, 333, 278, 278,
            556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 278, 278, 584, 584, 584, 556,
            1015, 667, 667, 722, 722, 667, 611, 778, 722, 278, 500, 667, 556, 833, 722, 778,
            667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 278, 278, 278, 469, 556,
            333, 556, 556, 500, 556, 556, 278, 556, 556, 222, 222, 500, 222, 833, 556, 556,
            556, 556, 333, 500, 278, 556, 500, 722, 500, 500, 500, 334, 260, 334, 584};

    /** Times-Roman, codes 32–126. */
    private static final short[] TIMES = {
            250, 333, 408, 500, 500, 833, 778, 180, 333, 333, 500, 564, 250, 333, 250, 278,
            500, 500, 500, 500, 500, 500, 500, 500, 500, 500, 278, 278, 564, 564, 564, 444,
            921, 722, 667, 667, 722, 611, 556, 722, 722, 333, 389, 722, 611, 889, 722, 722,
            556, 722, 667, 556, 611, 722, 722, 944, 722, 722, 611, 333, 278, 333, 469, 500,
            333, 444, 500, 444, 500, 444, 333, 500, 500, 278, 278, 500, 278, 778, 500, 500,
            500, 500, 333, 389, 278, 500, 500, 722, 500, 500, 444, 480, 200, 480, 541};

    /** The width of the text of one glyph in thousandths, by the base font's family. */
    static double width(@Nullable String baseFont, @Nullable String text) {
        String font = baseFont == null ? "" : baseFont;
        if (font.contains("Courier") || font.contains("Mono")) {
            return 600;
        }
        short[] table = font.contains("Times") || (font.contains("Serif") && !font.contains("Sans"))
                ? TIMES : HELVETICA;
        if (text == null || text.isEmpty()) {
            return 500;
        }
        char c = text.charAt(0);
        if (c > 126) {
            String decomposed = Normalizer.normalize(text.substring(0, 1), Normalizer.Form.NFD);
            c = decomposed.charAt(0);
        }
        if (c >= 32 && c <= 126) {
            return table[c - 32];
        }
        if (c == 0xA0) {
            return table[0];
        }
        return table == TIMES ? 500 : 556;
    }
}
