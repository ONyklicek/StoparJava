package cz.nyoncode.stopar.ui.theme;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The faces the window is set in, picked from what the machine has. */
public final class Fonts {

    private static final Set<String> INSTALLED = new HashSet<>(Arrays.asList(
            GraphicsEnvironment.isHeadless() ? new String[0]
                    : GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));

    private static final String UI_FAMILY = first(Arrays.asList(
            "Segoe UI Variable Text", "Segoe UI", ".AppleSystemUIFont", "SF Pro Text", "Helvetica Neue",
            "Noto Sans", "Ubuntu", "DejaVu Sans"), Font.DIALOG);

    private static final String MONO_FAMILY = first(Arrays.asList(
            "Cascadia Mono", "Consolas", "SF Mono", "Menlo", "JetBrains Mono", "DejaVu Sans Mono", "Courier New"),
            Font.MONOSPACED);

    /** Base size in points; at 96 dpi that is pixels. */
    public static final int BASE = 13;

    private Fonts() {
    }

    private static String first(List<String> candidates, String fallback) {
        for (String candidate : candidates) {
            if (INSTALLED.contains(candidate)) {
                return candidate;
            }
        }
        return fallback;
    }

    public static Font ui() {
        return new Font(UI_FAMILY, Font.PLAIN, BASE);
    }

    public static Font ui(float size) {
        return ui().deriveFont(size);
    }

    public static Font semibold(float size) {
        return ui().deriveFont(Font.BOLD, size);
    }

    public static Font mono(float size) {
        return new Font(MONO_FAMILY, Font.PLAIN, Math.round(size)).deriveFont(size);
    }

    /** Uppercase captions: "KDE HLEDAT", "NÁHLED". */
    public static Font caption() {
        return semibold(11f);
    }
}
