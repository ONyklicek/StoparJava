package cz.nyoncode.stopar.formats.cellformat;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.annotation.Nullable;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * A date format code compiled once and applied to serial numbers. Excel spells minutes and months
 * with the same letter; which one an "m" is follows POI's reading of Excel's rule — minutes right
 * after an hour or right before seconds, a month otherwise.
 */
@Immutable
final class DatePattern {

    private static final int LITERAL = 0;
    private static final int YEAR = 1;
    private static final int MONTH = 2;
    private static final int DAY = 3;
    private static final int HOUR = 4;
    private static final int MINUTE = 5;
    private static final int SECOND = 6;
    private static final int AM_PM = 7;
    private static final int ELAPSED_HOURS = 8;
    private static final int ELAPSED_MINUTES = 9;
    private static final int ELAPSED_SECONDS = 10;
    private static final int FRACTION = 11;

    private static final long DAY_MILLIS = 86_400_000L;

    /** 31 December 9999, the last day Excel can show. */
    private static final double LAST_SERIAL = 2958466;

    private final int[] kinds;
    private final int[] counts;
    private final String[] literals;
    private final boolean twelveHour;
    private final boolean genitive;

    private DatePattern(List<Token> tokens) {
        int size = tokens.size();
        kinds = new int[size];
        counts = new int[size];
        literals = new String[size];
        boolean ampm = false;
        boolean dayNumber = false;
        for (int i = 0; i < size; i++) {
            Token token = tokens.get(i);
            kinds[i] = token.kind;
            counts[i] = token.count;
            literals[i] = token.literal;
            ampm |= token.kind == AM_PM;
            dayNumber |= token.kind == DAY && token.count <= 2;
        }
        twelveHour = ampm;
        genitive = dayNumber;
    }

    private static final class Token {
        int kind;
        final int count;
        final String literal;

        Token(int kind, int count, String literal) {
            this.kind = kind;
            this.count = count;
            this.literal = literal;
        }
    }

    static DatePattern compile(String code) {
        String section = NumberPattern.sections(code).get(0);
        List<Token> tokens = new ArrayList<>();
        int n = section.length();
        int i = 0;
        while (i < n) {
            char c = section.charAt(i);
            if (c == '"') {
                int close = section.indexOf('"', i + 1);
                if (close < 0) {
                    close = n;
                }
                tokens.add(literal(section.substring(i + 1, close)));
                i = close + 1;
            } else if (c == '\\') {
                if (i + 1 < n) {
                    tokens.add(literal(String.valueOf(section.charAt(i + 1))));
                }
                i += 2;
            } else if (c == '_') {
                tokens.add(literal(" "));
                i += 2;
            } else if (c == '*') {
                i += 2;
            } else if (c == '[') {
                int close = section.indexOf(']', i);
                if (close < 0) {
                    break;
                }
                bracket(section.substring(i + 1, close), tokens);
                i = close + 1;
            } else if (section.regionMatches(true, i, "AM/PM", 0, 5)) {
                tokens.add(new Token(AM_PM, 1, ""));
                i += 5;
            } else if (section.regionMatches(true, i, "A/P", 0, 3)) {
                tokens.add(new Token(AM_PM, 1, ""));
                i += 3;
            } else if ("ymdhsYMDHS".indexOf(c) >= 0) {
                char lower = Character.toLowerCase(c);
                int run = 0;
                while (i + run < n && Character.toLowerCase(section.charAt(i + run)) == lower) {
                    run++;
                }
                tokens.add(new Token(kindOf(lower), run, ""));
                i += run;
                if (lower == 's' && i + 1 < n && section.charAt(i) == '.' && section.charAt(i + 1) == '0') {
                    int zeros = 0;
                    while (i + 1 + zeros < n && section.charAt(i + 1 + zeros) == '0') {
                        zeros++;
                    }
                    tokens.add(new Token(FRACTION, Math.min(zeros, 3), ""));
                    i += 1 + zeros;
                }
            } else {
                tokens.add(literal(String.valueOf(c)));
                i++;
            }
        }
        resolveMinutes(tokens);
        return new DatePattern(tokens);
    }

    private static Token literal(String text) {
        return new Token(LITERAL, 0, text);
    }

    private static int kindOf(char lower) {
        switch (lower) {
            case 'y':
                return YEAR;
            case 'm':
                return MONTH;
            case 'd':
                return DAY;
            case 'h':
                return HOUR;
            default:
                return SECOND;
        }
    }

    private static void bracket(String inner, List<Token> tokens) {
        if (!inner.isEmpty() && sameLetter(inner, 'h')) {
            tokens.add(new Token(ELAPSED_HOURS, inner.length(), ""));
        } else if (!inner.isEmpty() && sameLetter(inner, 'm')) {
            tokens.add(new Token(ELAPSED_MINUTES, inner.length(), ""));
        } else if (!inner.isEmpty() && sameLetter(inner, 's')) {
            tokens.add(new Token(ELAPSED_SECONDS, inner.length(), ""));
        } else if (inner.startsWith("$")) {
            int dash = inner.indexOf('-');
            String symbol = inner.substring(1, dash < 0 ? inner.length() : dash);
            if (!symbol.isEmpty()) {
                tokens.add(literal(symbol));
            }
        }
        // colours, conditions and [DBNum1] show nothing
    }

    private static boolean sameLetter(String text, char lower) {
        for (int i = 0; i < text.length(); i++) {
            if (Character.toLowerCase(text.charAt(i)) != lower) {
                return false;
            }
        }
        return true;
    }

    /** Minutes right after an hour, or right before seconds; a month otherwise. */
    private static void resolveMinutes(List<Token> tokens) {
        boolean monthLikely = true;
        List<Token> pending = new ArrayList<>();
        for (Token token : tokens) {
            switch (token.kind) {
                case ELAPSED_HOURS:
                case ELAPSED_MINUTES:
                case ELAPSED_SECONDS:
                case HOUR:
                    monthLikely = false;
                    break;
                case MONTH:
                    if (monthLikely) {
                        pending.add(token);
                    } else {
                        token.kind = MINUTE;
                    }
                    break;
                case SECOND:
                    for (Token month : pending) {
                        month.kind = MINUTE;
                    }
                    pending.clear();
                    monthLikely = true;
                    break;
                case YEAR:
                case DAY:
                case AM_PM:
                    monthLikely = true;
                    pending.clear();
                    break;
                case LITERAL:
                    for (int i = 0; i < token.literal.length(); i++) {
                        char c = token.literal.charAt(i);
                        if (Character.isLetter(c)) {
                            monthLikely = true;
                            pending.clear();
                        } else if (Character.isWhitespace(c)) {
                            pending.clear();
                        }
                    }
                    break;
                default:
                    break;
            }
        }
    }

    /** The serial as this pattern shows it, or null when it is no date Excel could show. */
    @Nullable String format(double serial, boolean date1904) {
        if (!(serial > -Double.MIN_VALUE) || serial >= LAST_SERIAL || Double.isNaN(serial)) {
            return null;
        }
        long wholeDays = (long) Math.floor(serial);
        long millis = (long) ((serial - wholeDays) * DAY_MILLIS + 0.5);
        LocalDate day;
        if (date1904) {
            day = LocalDate.of(1904, 1, 1).plusDays(wholeDays);
        } else {
            // Excel believes 29 February 1900 existed; every serial after it is one day ahead.
            day = LocalDate.of(1900, 1, 1).plusDays(wholeDays - 1 + (wholeDays < 61 ? 0 : -1));
        }
        LocalDateTime time = day.atStartOfDay().plusNanos(millis * 1_000_000L);
        long totalMillis = wholeDays * DAY_MILLIS + millis;

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < kinds.length; i++) {
            int count = counts[i];
            switch (kinds[i]) {
                case LITERAL:
                    sb.append(literals[i]);
                    break;
                case YEAR:
                    if (count <= 2) {
                        pad(sb, time.getYear() % 100, 2);
                    } else {
                        pad(sb, time.getYear(), 4);
                    }
                    break;
                case MONTH:
                    month(sb, time.getMonthValue() - 1, count);
                    break;
                case DAY:
                    if (count <= 2) {
                        pad(sb, time.getDayOfMonth(), count);
                    } else {
                        int weekday = time.getDayOfWeek().getValue() - 1;
                        sb.append(count == 3 ? Czech.DAYS_SHORT[weekday] : Czech.DAYS[weekday]);
                    }
                    break;
                case HOUR:
                    int hour = time.getHour();
                    if (twelveHour) {
                        hour = hour % 12 == 0 ? 12 : hour % 12;
                    }
                    pad(sb, hour, Math.min(count, 2));
                    break;
                case MINUTE:
                    pad(sb, time.getMinute(), Math.min(count, 2));
                    break;
                case SECOND:
                    pad(sb, time.getSecond(), Math.min(count, 2));
                    break;
                case AM_PM:
                    sb.append(time.getHour() < 12 ? Czech.AM : Czech.PM);
                    break;
                case ELAPSED_HOURS:
                    pad(sb, totalMillis / 3_600_000L, count);
                    break;
                case ELAPSED_MINUTES:
                    pad(sb, totalMillis / 60_000L, count);
                    break;
                case ELAPSED_SECONDS:
                    pad(sb, totalMillis / 1000L, count);
                    break;
                case FRACTION:
                    int fraction = (int) (millis % 1000);
                    sb.append(Czech.DECIMAL);
                    if (count == 1) {
                        sb.append(fraction / 100);
                    } else if (count == 2) {
                        pad(sb, fraction / 10, 2);
                    } else {
                        pad(sb, fraction, 3);
                    }
                    break;
                default:
                    break;
            }
        }
        return sb.toString();
    }

    private void month(StringBuilder sb, int month, int count) {
        if (count <= 2) {
            pad(sb, month + 1, count);
        } else if (count == 3) {
            sb.append(Czech.MONTHS_SHORT[month]);
        } else if (count == 4) {
            sb.append(genitive ? Czech.MONTHS_GENITIVE[month] : Czech.MONTHS[month]);
        } else {
            sb.append(Czech.MONTHS[month].charAt(0));
        }
    }

    private static void pad(StringBuilder sb, long value, int width) {
        String digits = Long.toString(value);
        for (int i = digits.length(); i < width; i++) {
            sb.append('0');
        }
        sb.append(digits);
    }
}
