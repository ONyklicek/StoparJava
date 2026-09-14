package cz.nyoncode.stopar.core.util;

/**
 * Character classes with the meaning the original application relied on. Java's own
 * {@link Character#isWhitespace} leaves out the no-break spaces, which is exactly the space a
 * Czech amount is grouped with, so it cannot stand in for them.
 */
public final class Chars {

    private Chars() {
    }

    /** Unicode white space including U+00A0, U+2007 and U+202F, plus the C0 separators and NEL. */
    public static boolean isWhiteSpace(char c) {
        if (c == ' ' || (c >= '\t' && c <= '\r') || c == 0x85 || c == 0xA0) {
            return true;
        }
        return c > 0xFF && Character.isSpaceChar(c);
    }

    /** Category Cc. */
    public static boolean isControl(char c) {
        return c < 0x20 || (c >= 0x7F && c < 0xA0);
    }

    /**
     * Code points Unicode reserves as "never a character". Text decoded out of a binary file is
     * full of them: the two bytes FE FF anywhere at an even offset in a .ppt or a .msg become U+FFFE.
     */
    public static boolean isNoncharacter(char c) {
        return (c & 0xFFFE) == 0xFFFE || (c >= 0xFDD0 && c <= 0xFDEF);
    }
}
