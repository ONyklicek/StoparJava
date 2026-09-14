package cz.nyoncode.stopar.ui.component;

import cz.nyoncode.stopar.ui.theme.Contrast;

import java.awt.Color;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The colour of a file-type chip: documents blue, sheets green, slides orange, PDF red. The palette
 * is picked for white paper, so on a dark pane the letters are lifted until they can be read.
 */
public final class FileTypes {

    private static final Map<String, Color> PALETTE = new HashMap<>();
    private static final Color FALLBACK = new Color(0x6B7B8C);

    static {
        put(0x3B7DD8, "docx", "docm", "doc", "dot", "odt");
        put(0x4E86C4, "rtf");
        put(0x1E9E5A, "xlsx", "xlsm", "xls", "xlt", "ods", "xlsb");
        put(0x2E8B57, "csv");
        put(0xD2603A, "pptx", "ppt", "pps", "odp");
        put(0xD3453F, "pdf");
        put(0x8A63C8, "zip");
        put(0xC08A2E, "eml", "msg");
        put(0x2F929E, "htm", "html", "xml", "json");
    }

    private FileTypes() {
    }

    private static void put(int rgb, String... extensions) {
        for (String extension : extensions) {
            PALETTE.put(extension, new Color(rgb));
        }
    }

    private static Color raw(String type) {
        Color colour = PALETTE.get(type.toLowerCase(Locale.ROOT));
        return colour == null ? FALLBACK : colour;
    }

    /** The pale plate a chip sits on: the file's own colour, barely there. */
    public static Color tint(String type) {
        return Contrast.withAlpha(raw(type), 0x33);
    }

    /** The colour the letters are written in, readable on the plate over the given surface. */
    public static Color ink(String type, Color surface) {
        return Contrast.readable(raw(type), Contrast.flatten(tint(type), surface));
    }

    /** What the chip says: at most four letters. */
    public static String label(String type) {
        if (type.isEmpty()) {
            return "—";
        }
        String lower = type.toLowerCase(Locale.ROOT);
        return lower.length() > 4 ? lower.substring(0, 4) : lower;
    }
}
