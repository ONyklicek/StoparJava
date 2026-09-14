package cz.nyoncode.stopar.formats.support;

import cz.nyoncode.stopar.core.annotation.Nullable;

/** Number parsing with the rules of .NET's invariant {@code TryParse}, which the attribute values were read with. */
public final class Numbers {

    private Numbers() {
    }

    /**
     * An integer with optional surrounding white space and sign, or null. Unlike
     * {@link Integer#parseInt} it accepts no digits but ASCII ones.
     */
    public static @Nullable Integer parseInt(@Nullable String text) {
        if (text == null) {
            return null;
        }
        int start = 0;
        int end = text.length();
        while (start < end && isSpace(text.charAt(start))) {
            start++;
        }
        while (end > start && isSpace(text.charAt(end - 1))) {
            end--;
        }
        if (start == end) {
            return null;
        }
        boolean negative = false;
        char first = text.charAt(start);
        if (first == '-' || first == '+') {
            negative = first == '-';
            start++;
            if (start == end) {
                return null;
            }
        }
        long value = 0;
        for (int i = start; i < end; i++) {
            char c = text.charAt(i);
            if (c < '0' || c > '9') {
                return null;
            }
            value = value * 10 + (c - '0');
            if (value > (long) Integer.MAX_VALUE + 1) {
                return null;
            }
        }
        long signed = negative ? -value : value;
        if (signed > Integer.MAX_VALUE || signed < Integer.MIN_VALUE) {
            return null;
        }
        return (int) signed;
    }

    /**
     * A floating-point number as {@code NumberStyles.Float} with the invariant culture reads it:
     * sign, digits, one decimal point, an exponent, white space around. No thousands separators,
     * no hexadecimal, no "NaN".
     */
    public static @Nullable Double parseDouble(String text) {
        int start = 0;
        int end = text.length();
        while (start < end && isSpace(text.charAt(start))) {
            start++;
        }
        while (end > start && isSpace(text.charAt(end - 1))) {
            end--;
        }
        int i = start;
        if (i < end && (text.charAt(i) == '-' || text.charAt(i) == '+')) {
            i++;
        }
        int digits = 0;
        while (i < end && isDigit(text.charAt(i))) {
            i++;
            digits++;
        }
        if (i < end && text.charAt(i) == '.') {
            i++;
            while (i < end && isDigit(text.charAt(i))) {
                i++;
                digits++;
            }
        }
        if (digits == 0) {
            return null;
        }
        if (i < end && (text.charAt(i) == 'e' || text.charAt(i) == 'E')) {
            i++;
            if (i < end && (text.charAt(i) == '-' || text.charAt(i) == '+')) {
                i++;
            }
            int exponent = 0;
            while (i < end && isDigit(text.charAt(i))) {
                i++;
                exponent++;
            }
            if (exponent == 0) {
                return null;
            }
        }
        if (i != end) {
            return null;
        }
        try {
            return Double.parseDouble(text.substring(start, end));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean isSpace(char c) {
        return c == ' ' || (c >= '\t' && c <= '\r');
    }
}
