package cz.nyoncode.stopar.core.util;

/** Czech plural forms: 1 soubor, 2 to 4 soubory, 0 and 5 or more souborů. */
public final class Plural {

    private Plural() {
    }

    public static String of(long count, String one, String few, String many) {
        long n = Math.abs(count);
        if (n == 1) {
            return one;
        }
        if (n >= 2 && n <= 4) {
            return few;
        }
        return many;
    }

    /** "3 soubory". */
    public static String count(long count, String one, String few, String many) {
        return count + " " + of(count, one, few, many);
    }
}
