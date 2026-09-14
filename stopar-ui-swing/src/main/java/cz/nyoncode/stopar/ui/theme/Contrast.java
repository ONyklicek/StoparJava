package cz.nyoncode.stopar.ui.theme;

import java.awt.Color;

/**
 * WCAG contrast, used to lift a colour picked for white paper until it reads on a dark pane — the
 * file-type chips, for one — instead of keeping two hand-picked palettes in step.
 */
public final class Contrast {

    /** WCAG AA for ordinary text. */
    public static final double MINIMUM = 4.5;

    private Contrast() {
    }

    /** The same colour moved towards white or black until it can be read on the background. */
    public static Color readable(Color colour, Color background, double minimum) {
        Color towards = luminance(background) < 0.18 ? Color.WHITE : Color.BLACK;
        Color moved = colour;
        for (int step = 0; step <= 20; step++) {
            if (ratio(moved, background) >= minimum) {
                return moved;
            }
            moved = mix(colour, towards, step / 20.0);
        }
        return moved;
    }

    public static Color readable(Color colour, Color background) {
        return readable(colour, background, MINIMUM);
    }

    /** The contrast of two colours, with the first laid over the second when it is not opaque. */
    public static double ratio(Color over, Color under) {
        double first = luminance(flatten(over, under));
        double second = luminance(under);
        return (Math.max(first, second) + 0.05) / (Math.min(first, second) + 0.05);
    }

    /** What a colour with an alpha actually looks like on a given background. */
    public static Color flatten(Color over, Color under) {
        if (over.getAlpha() == 255) {
            return over;
        }
        double a = over.getAlpha() / 255.0;
        return new Color(
                (int) Math.round(over.getRed() * a + under.getRed() * (1 - a)),
                (int) Math.round(over.getGreen() * a + under.getGreen() * (1 - a)),
                (int) Math.round(over.getBlue() * a + under.getBlue() * (1 - a)));
    }

    public static Color mix(Color from, Color to, double amount) {
        return new Color(
                (int) Math.round(from.getRed() + (to.getRed() - from.getRed()) * amount),
                (int) Math.round(from.getGreen() + (to.getGreen() - from.getGreen()) * amount),
                (int) Math.round(from.getBlue() + (to.getBlue() - from.getBlue()) * amount));
    }

    public static Color withAlpha(Color colour, int alpha) {
        return new Color(colour.getRed(), colour.getGreen(), colour.getBlue(), alpha);
    }

    static double luminance(Color color) {
        return 0.2126 * channel(color.getRed()) + 0.7152 * channel(color.getGreen()) + 0.0722 * channel(color.getBlue());
    }

    private static double channel(int value) {
        double v = value / 255.0;
        return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }
}
