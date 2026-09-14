package cz.nyoncode.stopar.core.query;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.util.Chars;
import cz.nyoncode.stopar.core.util.Texts;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoField;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * A comparison run on what a named group captured, which is the half a regular expression cannot do.
 * "Over a hundred thousand" is not a shape.
 */
@Immutable
public final class ValueTest {

    private static final Pattern NUMBER = Pattern.compile("[+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][+-]?\\d+)?");

    private static final DateTimeFormatter[] DATE_FORMATS = {
            strict("d.M.uuuu"), strict("dd.MM.uuuu"), twoDigitYear("d.M."), twoDigitYear("dd.MM."), strict("uuuu-MM-dd")
    };

    private final String group;
    private final ValueKind kind;
    private final Relation relation;
    private final String value;
    private final String upper;

    public ValueTest(String group, ValueKind kind, Relation relation, String value, String upper) {
        this.group = group;
        this.kind = kind;
        this.relation = relation;
        this.value = value;
        this.upper = upper;
    }

    public String group() {
        return group;
    }

    public ValueKind kind() {
        return kind;
    }

    public Relation relation() {
        return relation;
    }

    public String value() {
        return value;
    }

    public String upper() {
        return upper;
    }

    public boolean holds(String captured) {
        switch (kind) {
            case NUMBER:
                return compare(number(captured), number(value), number(upper));
            case DATE:
                return compare(date(captured), date(value), date(upper));
            default:
                return Texts.trim(captured).equalsIgnoreCase(value);
        }
    }

    private <T extends Comparable<T>> boolean compare(@Nullable T actual, @Nullable T wanted, @Nullable T high) {
        if (actual == null || wanted == null) {
            return false;
        }
        int order = actual.compareTo(wanted);
        switch (relation) {
            case IS:
                return order == 0;
            case GREATER_THAN:
                return order > 0;
            case LESS_THAN:
                return order < 0;
            case BETWEEN:
                return order >= 0 && high != null && actual.compareTo(high) <= 0;
            default:
                return true;
        }
    }

    /**
     * Reads a number the way it turns up in a document: thousands grouped with a space that may or may
     * not be the one on the keyboard, and a comma or a dot for the decimals.
     */
    public static @Nullable Double number(@Nullable String text) {
        if (Texts.isBlank(text)) {
            return null;
        }
        String cleaned = stripSpaces(text).replace(',', '.');
        if (!NUMBER.matcher(cleaned).matches()) {
            return null;
        }
        try {
            return Double.parseDouble(cleaned);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Reads a Czech date, with or without the spaces people put after the dots. */
    public static @Nullable LocalDate date(@Nullable String text) {
        if (Texts.isBlank(text)) {
            return null;
        }
        String cleaned = stripSpaces(text);
        for (DateTimeFormatter format : DATE_FORMATS) {
            try {
                return LocalDate.parse(cleaned, format);
            } catch (DateTimeParseException e) {
                // next format
            }
        }
        return null;
    }

    private static String stripSpaces(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!Chars.isWhiteSpace(c)) {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static DateTimeFormatter strict(String pattern) {
        return DateTimeFormatter.ofPattern(pattern, Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);
    }

    /** {@code d.M.yy}: a two-digit year lands in 1950 to 2049, as it did in .NET. */
    private static DateTimeFormatter twoDigitYear(String dayMonth) {
        return new DateTimeFormatterBuilder()
                .appendPattern(dayMonth)
                .appendValueReduced(ChronoField.YEAR, 2, 2, 1950)
                .toFormatter(Locale.ROOT)
                .withResolverStyle(ResolverStyle.STRICT);
    }
}
