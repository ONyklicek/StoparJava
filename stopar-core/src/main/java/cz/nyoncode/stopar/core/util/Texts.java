package cz.nyoncode.stopar.core.util;

import cz.nyoncode.stopar.core.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** String helpers with the white-space rules of {@link Chars}. */
public final class Texts {

    private Texts() {
    }

    public static boolean hasText(@Nullable CharSequence text) {
        if (text == null) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            if (!Chars.isWhiteSpace(text.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    public static boolean isBlank(@Nullable CharSequence text) {
        return !hasText(text);
    }

    public static String trim(String text) {
        int start = 0;
        int end = text.length();
        while (start < end && Chars.isWhiteSpace(text.charAt(start))) {
            start++;
        }
        while (end > start && Chars.isWhiteSpace(text.charAt(end - 1))) {
            end--;
        }
        return start == 0 && end == text.length() ? text : text.substring(start, end);
    }

    public static String trimStart(String text) {
        int start = 0;
        while (start < text.length() && Chars.isWhiteSpace(text.charAt(start))) {
            start++;
        }
        return text.substring(start);
    }

    public static String trimEnd(String text) {
        int end = text.length();
        while (end > 0 && Chars.isWhiteSpace(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end);
    }

    public static String lower(String text) {
        return text.toLowerCase(Locale.ROOT);
    }

    public static String orEmpty(@Nullable String text) {
        return text == null ? "" : text;
    }

    /** Splits on any of the separators, trims every part and drops the empty ones. */
    public static List<String> splitTrimmed(@Nullable String text, String separators) {
        List<String> parts = new ArrayList<>();
        if (text == null) {
            return parts;
        }
        StringBuilder current = new StringBuilder();
        for (int i = 0; i <= text.length(); i++) {
            if (i == text.length() || separators.indexOf(text.charAt(i)) >= 0) {
                String part = trim(current.toString());
                if (!part.isEmpty()) {
                    parts.add(part);
                }
                current.setLength(0);
            } else {
                current.append(text.charAt(i));
            }
        }
        return parts;
    }

    public static String repeat(String text, int count) {
        StringBuilder sb = new StringBuilder(text.length() * Math.max(0, count));
        for (int i = 0; i < count; i++) {
            sb.append(text);
        }
        return sb.toString();
    }

    public static boolean startsWithIgnoreCase(String text, String prefix) {
        return text.regionMatches(true, 0, prefix, 0, prefix.length());
    }

    public static boolean endsWithIgnoreCase(String text, String suffix) {
        return text.length() >= suffix.length()
                && text.regionMatches(true, text.length() - suffix.length(), suffix, 0, suffix.length());
    }

    public static boolean containsIgnoreCase(String text, String part) {
        if (part.isEmpty()) {
            return true;
        }
        for (int i = 0; i + part.length() <= text.length(); i++) {
            if (text.regionMatches(true, i, part, 0, part.length())) {
                return true;
            }
        }
        return false;
    }
}
