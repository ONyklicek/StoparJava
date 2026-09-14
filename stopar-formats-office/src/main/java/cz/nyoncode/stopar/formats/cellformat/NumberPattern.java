package cz.nyoncode.stopar.formats.cellformat;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.annotation.Nullable;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * A number format code compiled once: up to four sections for positive, negative, zero and text,
 * digit placeholders {@code 0 # ?}, grouping and scaling commas, percent, scientific notation,
 * fractions, quoted and escaped literals. Written with the Czech separators whatever the machine
 * is set to.
 */
@Immutable
final class NumberPattern {

    private static final MathContext EXCEL_PRECISION = new MathContext(15, RoundingMode.HALF_UP);

    private final List<Section> sections;

    private NumberPattern(List<Section> sections) {
        this.sections = sections;
    }

    static NumberPattern compile(String code) {
        List<Section> sections = new ArrayList<>();
        for (String part : sections(code)) {
            sections.add(Section.compile(part));
        }
        return new NumberPattern(sections);
    }

    /** Splits a code on the semicolons that separate sections, not the ones inside quotes or brackets. */
    static List<String> sections(String code) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        boolean bracket = false;
        for (int i = 0; i < code.length(); i++) {
            char c = code.charAt(i);
            if (!quoted && !bracket && c == '\\' && i + 1 < code.length()) {
                current.append(c).append(code.charAt(++i));
                continue;
            }
            if (c == '"' && !bracket) {
                quoted = !quoted;
            } else if (c == '[' && !quoted) {
                bracket = true;
            } else if (c == ']' && !quoted) {
                bracket = false;
            } else if (c == ';' && !quoted && !bracket) {
                parts.add(current.toString());
                current.setLength(0);
                continue;
            }
            current.append(c);
        }
        parts.add(current.toString());
        return parts;
    }

    String format(double value) {
        boolean negative = value < 0;
        double abs = Math.abs(value);
        Section chosen;
        boolean minus = negative;

        Section first = sections.get(0);
        @Nullable Condition firstCondition = first.condition;
        @Nullable Condition secondCondition = sections.size() > 1 ? sections.get(1).condition : null;
        if (firstCondition != null || secondCondition != null) {
            if (firstCondition != null && firstCondition.test(value)) {
                chosen = first;
            } else if (secondCondition != null && secondCondition.test(value)) {
                chosen = sections.get(1);
            } else if (sections.size() > 2) {
                chosen = sections.get(2);
            } else if (sections.size() > 1 && secondCondition == null) {
                chosen = sections.get(1);
            } else {
                return CellFormatter.general(value);
            }
            // A section written for negative numbers carries its own sign, if any.
            @Nullable Condition chosenCondition = chosen.condition;
            minus = negative && (chosenCondition == null || !chosenCondition.onlyNegative());
        } else if (sections.size() == 1) {
            chosen = first;
        } else if (sections.size() == 2) {
            chosen = negative ? sections.get(1) : first;
            minus = false;
        } else {
            chosen = value > 0 ? first : negative ? sections.get(1) : sections.get(2);
            minus = false;
        }
        return chosen.format(abs, minus, sections.size());
    }

    /** A condition such as {@code [>=1000]}. */
    @Immutable
    static final class Condition {
        private final String operator;
        private final double bound;

        Condition(String operator, double bound) {
            this.operator = operator;
            this.bound = bound;
        }

        static @Nullable Condition parse(String inner) {
            String text = inner.trim();
            String operator;
            if (text.startsWith("<=") || text.startsWith(">=") || text.startsWith("<>")) {
                operator = text.substring(0, 2);
            } else if (text.startsWith("<") || text.startsWith(">") || text.startsWith("=")) {
                operator = text.substring(0, 1);
            } else {
                return null;
            }
            try {
                return new Condition(operator, Double.parseDouble(text.substring(operator.length()).trim()));
            } catch (NumberFormatException e) {
                return null;
            }
        }

        boolean test(double value) {
            switch (operator) {
                case "<":
                    return value < bound;
                case "<=":
                    return value <= bound;
                case ">":
                    return value > bound;
                case ">=":
                    return value >= bound;
                case "<>":
                    return value != bound;
                default:
                    return value == bound;
            }
        }

        boolean onlyNegative() {
            return ("<".equals(operator) && bound <= 0) || ("<=".equals(operator) && bound < 0);
        }
    }

    /** One section of a code. */
    @Immutable
    static final class Section {
        private static final int LITERAL = 0;
        private static final int DIGIT = 1;
        private static final int DOT = 2;
        private static final int COMMA = 3;
        private static final int PERCENT = 4;
        private static final int EXPONENT = 5;
        private static final int SLASH = 6;
        private static final int GENERAL = 7;
        private static final int TEXT = 8;

        private final int[] kinds;
        private final String[] values;
        private final @Nullable Condition condition;

        private Section(List<Integer> kinds, List<String> values, @Nullable Condition condition) {
            this.kinds = new int[kinds.size()];
            for (int i = 0; i < kinds.size(); i++) {
                this.kinds[i] = kinds.get(i);
            }
            this.values = values.toArray(new String[0]);
            this.condition = condition;
        }

        static Section compile(String code) {
            List<Integer> kinds = new ArrayList<>();
            List<String> values = new ArrayList<>();
            @Nullable Condition condition = null;
            boolean dot = false;
            int n = code.length();
            int i = 0;
            while (i < n) {
                char c = code.charAt(i);
                if (c == '"') {
                    int close = code.indexOf('"', i + 1);
                    if (close < 0) {
                        close = n;
                    }
                    add(kinds, values, LITERAL, code.substring(i + 1, close));
                    i = close + 1;
                } else if (c == '\\') {
                    if (i + 1 < n) {
                        add(kinds, values, LITERAL, String.valueOf(code.charAt(i + 1)));
                    }
                    i += 2;
                } else if (c == '_') {
                    // padding as wide as the next character: a space is the nearest thing in text
                    add(kinds, values, LITERAL, " ");
                    i += 2;
                } else if (c == '*') {
                    // fill to the column width: nothing in text
                    i += 2;
                } else if (c == '[') {
                    int close = code.indexOf(']', i);
                    if (close < 0) {
                        break;
                    }
                    String inner = code.substring(i + 1, close);
                    if (inner.startsWith("$")) {
                        int dash = inner.indexOf('-');
                        String symbol = inner.substring(1, dash < 0 ? inner.length() : dash);
                        if (!symbol.isEmpty()) {
                            add(kinds, values, LITERAL, symbol);
                        }
                    } else {
                        Condition parsed = Condition.parse(inner);
                        if (parsed != null) {
                            condition = parsed;
                        }
                    }
                    i = close + 1;
                } else if (c == '0' || c == '#' || c == '?') {
                    add(kinds, values, DIGIT, String.valueOf(c));
                    i++;
                } else if (c == '.' && !dot) {
                    dot = true;
                    add(kinds, values, DOT, ".");
                    i++;
                } else if (c == ',') {
                    add(kinds, values, COMMA, ",");
                    i++;
                } else if (c == '%') {
                    add(kinds, values, PERCENT, "%");
                    i++;
                } else if ((c == 'E' || c == 'e') && i + 1 < n && (code.charAt(i + 1) == '+' || code.charAt(i + 1) == '-')) {
                    add(kinds, values, EXPONENT, code.substring(i, i + 2));
                    i += 2;
                } else if (c == '/') {
                    add(kinds, values, SLASH, "/");
                    i++;
                } else if (code.regionMatches(true, i, "General", 0, 7)) {
                    add(kinds, values, GENERAL, "");
                    i += 7;
                } else if (c == '@') {
                    add(kinds, values, TEXT, "");
                    i++;
                } else {
                    add(kinds, values, LITERAL, String.valueOf(c));
                    i++;
                }
            }
            return new Section(kinds, values, condition);
        }

        private static void add(List<Integer> kinds, List<String> values, int kind, String value) {
            kinds.add(kind);
            values.add(value);
        }

        private int index(int kind) {
            for (int i = 0; i < kinds.length; i++) {
                if (kinds[i] == kind) {
                    return i;
                }
            }
            return -1;
        }

        private boolean has(int kind) {
            return index(kind) >= 0;
        }

        String format(double abs, boolean minus, int sectionCount) {
            if (!has(DIGIT)) {
                if (has(GENERAL) || has(TEXT)) {
                    return placeGeneral(abs, minus);
                }
                if (sectionCount < 3) {
                    // a code with no place for the number at all; show the number rather than the code
                    return CellFormatter.general(minus ? -abs : abs);
                }
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < kinds.length; i++) {
                    if (kinds[i] == LITERAL) {
                        sb.append(values[i]);
                    }
                }
                return sb.toString();
            }
            int slash = fractionSlash();
            String body = slash >= 0 ? fraction(abs, slash) : decimal(abs);
            return minus ? "-" + body : body;
        }

        private String placeGeneral(double abs, boolean minus) {
            StringBuilder sb = new StringBuilder(minus ? "-" : "");
            for (int i = 0; i < kinds.length; i++) {
                if (kinds[i] == GENERAL || kinds[i] == TEXT) {
                    sb.append(CellFormatter.general(abs));
                } else if (kinds[i] != DIGIT) {
                    sb.append(values[i]);
                }
            }
            return sb.toString();
        }

        /** The slash of a fraction: digit placeholders before it and a denominator after it. */
        private int fractionSlash() {
            int slash = index(SLASH);
            if (slash <= 0 || has(EXPONENT) || slash + 1 >= kinds.length || kinds[slash - 1] != DIGIT) {
                return -1;
            }
            int next = kinds[slash + 1];
            boolean denominator = next == DIGIT || (next == LITERAL && isDigits(values[slash + 1]));
            return denominator ? slash : -1;
        }

        private static boolean isDigits(String text) {
            if (text.isEmpty()) {
                return false;
            }
            for (int i = 0; i < text.length(); i++) {
                if (text.charAt(i) < '0' || text.charAt(i) > '9') {
                    return false;
                }
            }
            return true;
        }

        // ------------------------------------------------------------ decimal and scientific

        private String decimal(double abs) {
            int exponentAt = index(EXPONENT);
            int end = exponentAt >= 0 ? exponentAt : kinds.length;
            int dotAt = index(DOT);
            if (dotAt > end) {
                dotAt = -1;
            }
            int integerEnd = dotAt >= 0 ? dotAt : end;

            List<Integer> integerSlots = new ArrayList<>();
            List<Integer> fractionSlots = new ArrayList<>();
            List<Integer> exponentSlots = new ArrayList<>();
            for (int i = 0; i < kinds.length; i++) {
                if (kinds[i] != DIGIT) {
                    continue;
                }
                if (i < integerEnd) {
                    integerSlots.add(i);
                } else if (i < end) {
                    fractionSlots.add(i);
                } else {
                    exponentSlots.add(i);
                }
            }

            // Commas: between integer digits they group, after the last digit each one divides by a thousand.
            boolean grouping = false;
            int scale = 0;
            int lastMantissaDigit = -1;
            for (int i = 0; i < end; i++) {
                if (kinds[i] == DIGIT) {
                    lastMantissaDigit = i;
                }
            }
            boolean[] literalComma = new boolean[kinds.length];
            for (int i = 0; i < kinds.length; i++) {
                if (kinds[i] != COMMA) {
                    continue;
                }
                boolean digitBefore = false;
                for (int j = 0; j < i; j++) {
                    digitBefore |= kinds[j] == DIGIT;
                }
                if (!digitBefore) {
                    literalComma[i] = true;
                } else if (i < integerEnd && !integerSlots.isEmpty() && integerSlots.get(integerSlots.size() - 1) > i) {
                    grouping = true;
                } else if (i > lastMantissaDigit && i < end) {
                    scale++;
                } else if (i >= end) {
                    literalComma[i] = true;
                }
            }

            int percent = 0;
            for (int kind : kinds) {
                if (kind == PERCENT) {
                    percent++;
                }
            }

            BigDecimal number = new BigDecimal(abs).round(EXCEL_PRECISION)
                    .movePointRight(2 * percent).movePointLeft(3 * scale);
            int fractionDigits = fractionSlots.size();

            int exponent = 0;
            if (exponentAt >= 0) {
                int integerCount = Math.max(1, integerSlots.size());
                boolean engineering = integerSlots.size() > 1 && hasHash(integerSlots);
                if (number.signum() != 0) {
                    int magnitude = number.precision() - number.scale() - 1;
                    exponent = engineering ? Math.floorDiv(magnitude, integerCount) * integerCount
                            : magnitude - (integerCount - 1);
                    BigDecimal mantissa = number.movePointLeft(exponent).setScale(fractionDigits, RoundingMode.HALF_UP);
                    if (mantissa.precision() - mantissa.scale() > integerCount) {
                        exponent += engineering ? integerCount : 1;
                    }
                }
                number = number.movePointLeft(exponent);
            }
            number = number.setScale(fractionDigits, RoundingMode.HALF_UP);

            String plain = number.toPlainString();
            int point = plain.indexOf('.');
            String integerDigits = point < 0 ? plain : plain.substring(0, point);
            String fraction = point < 0 ? "" : plain.substring(point + 1);
            if ("0".equals(integerDigits)) {
                integerDigits = "";
            }

            String[] integerOut = integerOutput(integerSlots, integerDigits);
            int integerLength = 0;
            for (String part : integerOut) {
                integerLength += part.length();
            }

            // Trailing zeros of the decimals go where the placeholder is not a 0.
            int cut = fraction.length();
            while (cut > 0 && fraction.charAt(cut - 1) == '0' && !"0".equals(values[fractionSlots.get(cut - 1)])) {
                cut--;
            }

            StringBuilder sb = new StringBuilder();
            int integerSlot = 0;
            int emitted = 0;
            int fractionSlot = 0;
            boolean exponentWritten = false;
            for (int i = 0; i < kinds.length; i++) {
                switch (kinds[i]) {
                    case LITERAL:
                        sb.append(values[i]);
                        break;
                    case COMMA:
                        if (literalComma[i]) {
                            sb.append(',');
                        }
                        break;
                    case PERCENT:
                        sb.append('%');
                        break;
                    case SLASH:
                        sb.append('/');
                        break;
                    case GENERAL:
                    case TEXT:
                        break;
                    case DOT:
                        sb.append(Czech.DECIMAL);
                        break;
                    case EXPONENT:
                        sb.append(values[i].charAt(0));
                        if (exponent < 0) {
                            sb.append('-');
                        } else if (values[i].charAt(1) == '+') {
                            sb.append('+');
                        }
                        break;
                    default:
                        if (i < integerEnd) {
                            String part = integerOut[integerSlot++];
                            for (int k = 0; k < part.length(); k++) {
                                sb.append(part.charAt(k));
                                emitted++;
                                int remaining = integerLength - emitted;
                                if (grouping && remaining > 0 && remaining % 3 == 0) {
                                    sb.append(Czech.GROUPING);
                                }
                            }
                        } else if (i < end) {
                            int slot = fractionSlot++;
                            if (slot < cut) {
                                sb.append(fraction.charAt(slot));
                            } else if ("?".equals(values[i])) {
                                sb.append(' ');
                            }
                        } else if (!exponentWritten) {
                            exponentWritten = true;
                            String digits = Integer.toString(Math.abs(exponent));
                            int zeros = 0;
                            for (int slot : exponentSlots) {
                                if (!"#".equals(values[slot])) {
                                    zeros++;
                                }
                            }
                            for (int k = digits.length(); k < zeros; k++) {
                                sb.append('0');
                            }
                            sb.append(digits);
                        }
                        break;
                }
            }
            return sb.toString();
        }

        private boolean hasHash(List<Integer> slots) {
            for (int slot : slots) {
                if ("#".equals(values[slot])) {
                    return true;
                }
            }
            return false;
        }

        /** What each integer placeholder writes: the first one takes every digit there is no placeholder for. */
        private String[] integerOutput(List<Integer> slots, String digits) {
            String[] out = new String[slots.size()];
            int count = slots.size();
            int length = digits.length();
            for (int p = 0; p < count; p++) {
                int digit = p - (count - length);
                if (p == 0 && length > count) {
                    out[p] = digits.substring(0, length - count + 1);
                } else if (digit >= 0) {
                    out[p] = String.valueOf(digits.charAt(digit));
                } else {
                    String placeholder = values[slots.get(p)];
                    out[p] = "0".equals(placeholder) ? "0" : "?".equals(placeholder) ? " " : "";
                }
            }
            return out;
        }

        // ------------------------------------------------------------ fractions

        private String fraction(double abs, int slash) {
            int numeratorStart = slash;
            while (numeratorStart > 0 && kinds[numeratorStart - 1] == DIGIT) {
                numeratorStart--;
            }
            List<Integer> wholeSlots = new ArrayList<>();
            for (int i = 0; i < numeratorStart; i++) {
                if (kinds[i] == DIGIT) {
                    wholeSlots.add(i);
                }
            }
            int denominatorEnd = slash + 1;
            StringBuilder fixed = new StringBuilder();
            int denominatorSlots = 0;
            while (denominatorEnd < kinds.length && (kinds[denominatorEnd] == DIGIT
                    || (kinds[denominatorEnd] == LITERAL && isDigits(values[denominatorEnd])))) {
                if (kinds[denominatorEnd] == DIGIT) {
                    denominatorSlots++;
                } else {
                    fixed.append(values[denominatorEnd]);
                }
                denominatorEnd++;
            }

            boolean hasWhole = !wholeSlots.isEmpty();
            long whole = hasWhole ? (long) Math.floor(abs) : 0;
            double rest = abs - whole;
            long numerator;
            long denominator;
            if (denominatorSlots == 0 && fixed.length() > 0 && fixed.length() < 10) {
                denominator = Math.max(1, Long.parseLong(fixed.toString()));
                numerator = Math.round(rest * denominator);
            } else {
                long max = (long) Math.pow(10, Math.min(Math.max(1, denominatorSlots), 4)) - 1;
                denominator = 1;
                numerator = Math.round(rest);
                double best = Math.abs(rest - numerator);
                for (long d = 2; d <= max && best > 0; d++) {
                    long n = Math.round(rest * d);
                    double error = Math.abs(rest - (double) n / d);
                    if (error < best) {
                        best = error;
                        numerator = n;
                        denominator = d;
                    }
                }
            }
            if (hasWhole && numerator == denominator) {
                whole++;
                numerator = 0;
            }

            int numeratorSlots = slash - numeratorStart;
            StringBuilder sb = new StringBuilder();
            boolean wholeWritten = false;
            for (int i = 0; i < kinds.length; i++) {
                if (i >= numeratorStart && i < denominatorEnd) {
                    if (i == numeratorStart) {
                        if (hasWhole && numerator == 0) {
                            appendSpaces(sb, numeratorSlots + 1 + Math.max(denominatorSlots, fixed.length()));
                        } else {
                            String text = Long.toString(numerator);
                            appendSpaces(sb, numeratorSlots - text.length());
                            sb.append(text).append('/');
                            String under = Long.toString(denominator);
                            sb.append(under);
                            appendSpaces(sb, denominatorSlots - under.length());
                        }
                    }
                    continue;
                }
                if (kinds[i] == DIGIT) {
                    if (!wholeWritten) {
                        wholeWritten = true;
                        if (whole != 0 || numerator == 0) {
                            sb.append(whole);
                        }
                    }
                } else if (kinds[i] == LITERAL) {
                    sb.append(values[i]);
                } else if (kinds[i] == PERCENT) {
                    sb.append('%');
                } else if (kinds[i] == DOT) {
                    sb.append(Czech.DECIMAL);
                }
            }
            return sb.toString();
        }

        private static void appendSpaces(StringBuilder sb, int count) {
            for (int i = 0; i < count; i++) {
                sb.append(' ');
            }
        }
    }
}
