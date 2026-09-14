package cz.nyoncode.stopar.formats.cellformat;

import cz.nyoncode.stopar.core.annotation.Nullable;

import java.util.regex.Pattern;

/**
 * Whether a number format shows a date. A date is stored as a plain number and only its format says
 * otherwise, so this decides between "46034" and "12.01.2026". The rules are those of POI's
 * {@code DateUtil.isADateFormat}, which the original reader relied on.
 */
public final class DateFormats {

    private static final Pattern LOCALE_PREFIX = Pattern.compile("^\\[\\$-.*?]");
    private static final Pattern COLOUR_PREFIX = Pattern.compile("^\\[[a-zA-Z]+]");
    private static final Pattern DATE_LETTERS = Pattern.compile("[yYmMdDhHsS]");
    private static final Pattern DATE_ONLY = Pattern.compile("^[\\[\\]yYmMdDhHsS\\-T/\u5E74\u6708\u65E5,. :\"\\\\]+0*[ampAMP/]*$");
    private static final Pattern ELAPSED = Pattern.compile("^\\[([hH]+|[mM]+|[sS]+)]");
    private static final Pattern DB_NUM = Pattern.compile("^\\[DBNum([123])]");

    private DateFormats() {
    }

    /** The built-in ids that are dates whatever code the file puts next to them. */
    public static boolean isInternalDateFormat(int formatId) {
        return (formatId >= 0x0E && formatId <= 0x16) || (formatId >= 0x2D && formatId <= 0x2F);
    }

    public static boolean isDateFormat(int formatId, @Nullable String code) {
        if (isInternalDateFormat(formatId)) {
            return true;
        }
        if (code == null || code.isEmpty()) {
            return false;
        }

        StringBuilder sb = new StringBuilder(code.length());
        for (int i = 0; i < code.length(); i++) {
            char c = code.charAt(i);
            if (i < code.length() - 1) {
                char next = code.charAt(i + 1);
                if (c == '\\' && (next == '-' || next == ',' || next == '.' || next == ' ' || next == '\\')) {
                    continue;
                }
                if (c == ';' && next == '@') {
                    i++;
                    continue;
                }
            }
            sb.append(c);
        }
        String fs = sb.toString();

        if (ELAPSED.matcher(fs).matches()) {
            return true;
        }
        fs = DB_NUM.matcher(fs).replaceAll("");
        fs = LOCALE_PREFIX.matcher(fs).replaceAll("");
        fs = COLOUR_PREFIX.matcher(fs).replaceAll("");

        // Only the first section counts: "dd/mm/yy;[red]dd/mm/yy" is still a date.
        int separator = fs.indexOf(';');
        if (0 < separator && separator < fs.length() - 1) {
            fs = fs.substring(0, separator);
        }
        if (!DATE_LETTERS.matcher(fs).find()) {
            return false;
        }
        return DATE_ONLY.matcher(fs).matches();
    }
}
