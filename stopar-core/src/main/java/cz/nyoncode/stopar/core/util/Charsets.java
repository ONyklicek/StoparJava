package cz.nyoncode.stopar.core.util;

import cz.nyoncode.stopar.core.annotation.Nullable;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * The legacy code pages local documents are written in. Oracle and OpenJDK 8 ship them in the
 * extended charset provider; a JRE without it falls back to the closest standard charset.
 */
public final class Charsets {

    /** Central European Windows, the usual code page of Czech text files. */
    public static final Charset ANSI = find("windows-1250", StandardCharsets.ISO_8859_1);

    /** Western Windows, the default of RTF and of Word 97 byte pieces. */
    public static final Charset WINDOWS_1252 = find("windows-1252", StandardCharsets.ISO_8859_1);

    /** The DOS code page Czech Windows writes ZIP entry names in. */
    public static final Charset OEM = find("IBM852", find("IBM437", StandardCharsets.ISO_8859_1));

    private Charsets() {
    }

    public static Charset find(String name, Charset fallback) {
        Charset found = tryFind(name);
        return found == null ? fallback : found;
    }

    /** A charset by name, or null when this runtime does not have it. */
    public static @Nullable Charset tryFind(String name) {
        try {
            return Charset.forName(name);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** A Windows code page by number, as RTF declares it with {@code \ansicpg1250}. */
    public static @Nullable Charset codePage(int number) {
        switch (number) {
            case 65001:
                return StandardCharsets.UTF_8;
            case 1200:
                return StandardCharsets.UTF_16LE;
            case 20127:
                return StandardCharsets.US_ASCII;
            case 28591:
                return StandardCharsets.ISO_8859_1;
            case 28592:
                return tryFind("ISO-8859-2");
            default:
                if (number >= 1250 && number <= 1258) {
                    return tryFind("windows-" + number);
                }
                if (number == 437 || number == 850 || number == 852 || number == 866) {
                    return tryFind("IBM" + number);
                }
                return tryFind("x-windows-" + number);
        }
    }
}
