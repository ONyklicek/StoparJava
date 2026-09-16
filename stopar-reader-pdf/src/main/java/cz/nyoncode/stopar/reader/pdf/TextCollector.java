package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;

/**
 * Turns positioned glyphs into lines of text in the order the content stream draws them. A space
 * goes in where the pen jumps forward by more than a fraction of the font size, a line break where
 * the baseline moves; glyphs drawn twice on top of each other (the poor man's bold) are kept once.
 */
@NotThreadSafe
final class TextCollector {

    /** A forward gap larger than this share of the font size separates words. */
    static final double WORD_GAP = 0.17;
    /** A baseline shift larger than this share of the font size starts a new line. */
    private static final double LINE_SHIFT = 0.5;
    /** A jump back along the same baseline by more than this share of the font size separates runs. */
    private static final double BACK_JUMP = 0.5;
    /** Glyphs closer than this share of the font size to an identical recent glyph are duplicates. */
    private static final double DUPLICATE = 0.1;
    private static final int RECENT = 32;

    /** Text of one page is cut here; nothing readable is that long. */
    private static final int MAX_CHARS = 16 * 1024 * 1024;

    private final StringBuilder out = new StringBuilder();
    private boolean hasPrevious;
    private double endX;
    private double endY;
    private double previousSize;
    private boolean spaceRequested;
    private boolean lineRequested;

    private final @Nullable String[] recentText = new String[RECENT];
    private final double[] recentX = new double[RECENT];
    private final double[] recentY = new double[RECENT];
    private int recentCount;
    private int recentNext;
    /** The rightmost remembered glyph: text running left to right is past it, and needs no closer look. */
    private double recentMaxX = Double.NEGATIVE_INFINITY;

    /**
     * One glyph.
     *
     * @param text       its text, empty when unknown (it still moves the pen)
     * @param x          origin in device space
     * @param y          origin in device space
     * @param advanceX   displacement to the next glyph's origin, in device space
     * @param advanceY   displacement to the next glyph's origin, in device space
     * @param directionX unit vector of the writing direction
     * @param directionY unit vector of the writing direction
     * @param size       font size in device space
     */
    void glyph(String text, double x, double y, double advanceX, double advanceY,
               double directionX, double directionY, double size) {
        double s = size > 1e-6 && !Double.isInfinite(size) ? size : 1;
        double advance = Math.abs(advanceX) + Math.abs(advanceY);
        // glyphs without width all sit at one point; only glyphs that move the pen can be duplicates
        if (!text.isEmpty() && advance > DUPLICATE * s && isDuplicate(text, x, y, s)) {
            endX = x + advanceX;
            endY = y + advanceY;
            return;
        }
        if (hasPrevious) {
            double dx = x - endX;
            double dy = y - endY;
            double along = dx * directionX + dy * directionY;
            double across = dy * directionX - dx * directionY;
            double reference = Math.max(s, previousSize);
            if (Math.abs(across) > LINE_SHIFT * reference) {
                lineRequested = true;
            } else if (along > WORD_GAP * reference || along < -BACK_JUMP * reference) {
                spaceRequested = true;
            }
        }
        // a glyph without text still separates what is around it, so the break waits for the next one
        if (!text.isEmpty()) {
            if (lineRequested) {
                newLine();
            } else if (spaceRequested) {
                space();
            }
            lineRequested = false;
            spaceRequested = false;
            append(text);
            remember(text, x, y);
        }
        hasPrevious = true;
        endX = x + advanceX;
        endY = y + advanceY;
        previousSize = s;
    }

    /** A TJ adjustment big enough to be a word space whatever the geometry says. */
    void requestSpace() {
        spaceRequested = true;
    }

    /** The text so far, lines trimmed at the end, blank lines dropped. */
    String text() {
        StringBuilder result = new StringBuilder(out.length());
        int lineStart = 0;
        for (int i = 0; i <= out.length(); i++) {
            if (i == out.length() || out.charAt(i) == '\n') {
                int end = i;
                while (end > lineStart && out.charAt(end - 1) == ' ') {
                    end--;
                }
                int start = lineStart;
                while (start < end && out.charAt(start) == ' ') {
                    start++;
                }
                if (end > start) {
                    if (result.length() > 0) {
                        result.append('\n');
                    }
                    result.append(out, start, end);
                }
                lineStart = i + 1;
            }
        }
        return result.toString();
    }

    private void space() {
        int length = out.length();
        if (length > 0 && out.charAt(length - 1) != ' ' && out.charAt(length - 1) != '\n') {
            out.append(' ');
        }
    }

    private void newLine() {
        int length = out.length();
        if (length > 0 && out.charAt(length - 1) != '\n') {
            out.append('\n');
        }
    }

    private void append(String text) {
        if (out.length() >= MAX_CHARS) {
            return;
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case 0xFB00:
                    out.append("ff");
                    break;
                case 0xFB01:
                    out.append("fi");
                    break;
                case 0xFB02:
                    out.append("fl");
                    break;
                case 0xFB03:
                    out.append("ffi");
                    break;
                case 0xFB04:
                    out.append("ffl");
                    break;
                case 0xFB05:
                case 0xFB06:
                    out.append("st");
                    break;
                case '\t':
                    space();
                    break;
                case ' ':
                    space();
                    break;
                default:
                    if (c > 0x20 && !(c >= 0x7F && c < 0xA0) && c != 0xFFFD && c != 0xFFFE && c != 0xFFFF
                            && !(c >= 0xE000 && c <= 0xF8FF)) {
                        out.append(c);
                    }
                    break;
            }
        }
    }

    private boolean isDuplicate(String text, double x, double y, double size) {
        double tolerance = DUPLICATE * size;
        if (x - recentMaxX >= tolerance) {
            return false;
        }
        for (int i = 0; i < recentCount; i++) {
            if (Math.abs(recentX[i] - x) < tolerance && Math.abs(recentY[i] - y) < tolerance
                    && text.equals(recentText[i])) {
                return true;
            }
        }
        return false;
    }

    private void remember(String text, double x, double y) {
        boolean evictsMax = recentCount == RECENT && recentX[recentNext] >= recentMaxX;
        recentText[recentNext] = text;
        recentX[recentNext] = x;
        recentY[recentNext] = y;
        recentNext = (recentNext + 1) % RECENT;
        recentCount = Math.min(RECENT, recentCount + 1);
        if (evictsMax) {
            recentMaxX = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < recentCount; i++) {
                recentMaxX = Math.max(recentMaxX, recentX[i]);
            }
        } else {
            recentMaxX = Math.max(recentMaxX, x);
        }
    }
}
