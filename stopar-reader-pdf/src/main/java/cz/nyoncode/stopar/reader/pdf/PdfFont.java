package cz.nyoncode.stopar.reader.pdf;

/**
 * What the text operators need from a font: how to split a string into character codes, what text
 * each code stands for, and how far each moves the pen.
 */
abstract class PdfFont {

    /**
     * The code starting at {@code pos}, packed as {@code length << 32 | code}. At least one byte is
     * always consumed, so a caller cannot loop forever on damaged data.
     */
    abstract long next(byte[] data, int pos);

    /** The text of a code; empty when it is not known, which drops the glyph rather than guessing. */
    abstract String text(int code, int length);

    /** Horizontal displacement in text space for a font size of 1. */
    abstract double width(int code, int length);

    /** Whether the font writes top to bottom. */
    boolean isVertical() {
        return false;
    }

    /** Vertical displacement in text space for a font size of 1; negative is downwards. */
    double verticalAdvance(int code, int length) {
        return -1;
    }

    /** How much larger the glyphs are than the font size says; only Type 3 fonts differ from 1. */
    double sizeScale() {
        return 1;
    }

    /**
     * Whether a mapped text is worth using: something other than control characters, the
     * replacement character and private-use code points, which are what broken ToUnicode maps are
     * full of.
     */
    static boolean usable(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 0x20 && !(c >= 0x7F && c < 0xA0) && c != 0xFFFD && !(c >= 0xE000 && c <= 0xF8FF)) {
                return true;
            }
        }
        return false;
    }
}
