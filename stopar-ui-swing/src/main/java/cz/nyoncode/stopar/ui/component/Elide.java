package cz.nyoncode.stopar.ui.component;

import java.awt.FontMetrics;

/** Cutting text to a width with an ellipsis: at the end for names, in the middle for paths. */
public final class Elide {

    private static final String ELLIPSIS = "…";

    private Elide() {
    }

    /** The text cut at the end so it fits. */
    public static String end(String text, FontMetrics metrics, int width) {
        if (metrics.stringWidth(text) <= width) {
            return text;
        }
        int ellipsis = metrics.stringWidth(ELLIPSIS);
        int low = 0;
        int high = text.length();
        while (low < high) {
            int mid = (low + high + 1) / 2;
            if (metrics.stringWidth(text.substring(0, mid)) + ellipsis <= width) {
                low = mid;
            } else {
                high = mid - 1;
            }
        }
        return low <= 0 ? ELLIPSIS : text.substring(0, low) + ELLIPSIS;
    }

    /**
     * A path cut in the middle: the root plus as many trailing folders as fit ("S:\…\Faktury\2026"),
     * then just "…\last", then characters trimmed from the left. Where a file is kept is told by both
     * ends of its path, and the start of it is the same for every row.
     */
    public static String path(String path, FontMetrics metrics, int width) {
        if (metrics.stringWidth(path) <= width) {
            return path;
        }
        char separator = path.indexOf('\\') >= 0 ? '\\' : '/';
        String[] parts = path.split(separator == '\\' ? "\\\\" : "/", -1);
        if (parts.length >= 3) {
            String root = parts[0].isEmpty() && parts.length > 1 ? separator + parts[1] : parts[0];
            int firstTail = parts[0].isEmpty() ? 2 : 1;
            for (int from = firstTail + 1; from < parts.length; from++) {
                StringBuilder sb = new StringBuilder(root).append(separator).append(ELLIPSIS);
                for (int i = from; i < parts.length; i++) {
                    sb.append(separator).append(parts[i]);
                }
                if (metrics.stringWidth(sb.toString()) <= width) {
                    return sb.toString();
                }
            }
            String last = ELLIPSIS + separator + parts[parts.length - 1];
            if (metrics.stringWidth(last) <= width) {
                return last;
            }
        }
        int ellipsis = metrics.stringWidth(ELLIPSIS);
        int start = 0;
        while (start < path.length() && metrics.stringWidth(path.substring(start)) + ellipsis > width) {
            start++;
        }
        return ELLIPSIS + path.substring(Math.min(start, path.length()));
    }
}
