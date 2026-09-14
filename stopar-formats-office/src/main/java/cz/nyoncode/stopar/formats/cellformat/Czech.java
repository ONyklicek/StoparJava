package cz.nyoncode.stopar.formats.cellformat;

import cz.nyoncode.stopar.core.annotation.Nullable;

/**
 * Numbers and dates out of a spreadsheet are rendered the Czech way whatever the machine's regional
 * settings happen to say. The audience, the documents and the rest of the window are Czech: a cell
 * that showed 12,480.50 or 1/12/2026 could not be found by typing what anybody here would type.
 *
 * <p>Spelled out here rather than taken from {@link java.util.Locale}: Java 8 and later versions
 * disagree about Czech month abbreviations, and the output must not depend on the runtime.
 */
public final class Czech {

    /** Groups thousands: the no-break space, not the one on the keyboard. */
    public static final char GROUPING = '\u00A0';

    public static final char DECIMAL = ',';

    static final String[] MONTHS = {
            "leden", "únor", "březen", "duben", "květen", "červen",
            "červenec", "srpen", "září", "říjen", "listopad", "prosinec"};

    /** "12. ledna": a full month name next to a day number takes the genitive, as .NET writes it. */
    static final String[] MONTHS_GENITIVE = {
            "ledna", "února", "března", "dubna", "května", "června",
            "července", "srpna", "září", "října", "listopadu", "prosince"};

    static final String[] MONTHS_SHORT = {
            "led", "úno", "bře", "dub", "kvě", "čvn", "čvc", "srp", "zář", "říj", "lis", "pro"};

    /** Monday first, as {@link java.time.DayOfWeek} counts. */
    static final String[] DAYS = {"pondělí", "úterý", "středa", "čtvrtek", "pátek", "sobota", "neděle"};

    static final String[] DAYS_SHORT = {"po", "út", "st", "čt", "pá", "so", "ne"};

    static final String AM = "dop.";
    static final String PM = "odp.";

    private Czech() {
    }

    /**
     * The format ids a spreadsheet leaves to whatever machine opens it: 14 to 17 are the short date and
     * its variations, 22 is date and time. The file stores only the number, and the built-in table
     * answers with the American pattern — so these are spelled out instead, in lower case, because
     * that is how a format code spells a date. 14 and 22 are .NET's Czech short date {@code dd.MM.yyyy}
     * and short time {@code H:mm}.
     */
    public static @Nullable String datePatternFor(int formatId) {
        switch (formatId) {
            case 14:
                return "dd.mm.yyyy";
            case 15:
                return "d. mmm yy";
            case 16:
                return "d. mmm";
            case 17:
                return "mmm yy";
            case 22:
                return "dd.mm.yyyy h:mm";
            default:
                return null;
        }
    }
}
