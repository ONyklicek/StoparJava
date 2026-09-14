package cz.nyoncode.stopar.testkit.pdf;

/** Helvetica's widths of printable ASCII, in thousandths of the font size; 556 for anything else. */
final class HelveticaWidths {

    private static final short[] WIDTHS = {
            278, 278, 355, 556, 556, 889, 667, 191, 333, 333, 389, 584, 278, 333, 278, 278,
            556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 278, 278, 584, 584, 584, 556,
            1015, 667, 667, 722, 722, 667, 611, 778, 722, 278, 500, 667, 556, 833, 722, 778,
            667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 278, 278, 278, 469, 556,
            333, 556, 556, 500, 556, 556, 278, 556, 556, 222, 222, 500, 222, 833, 556, 556,
            556, 556, 333, 500, 278, 556, 500, 722, 500, 500, 500, 334, 260, 334, 584};

    private HelveticaWidths() {
    }

    static int width(char c) {
        return c >= 32 && c <= 126 ? WIDTHS[c - 32] : 556;
    }

    /** The width of a whole string at a font size, in points. */
    static double width(String text, double size) {
        double total = 0;
        for (int i = 0; i < text.length(); i++) {
            total += width(text.charAt(i));
        }
        return total * size / 1000;
    }
}
