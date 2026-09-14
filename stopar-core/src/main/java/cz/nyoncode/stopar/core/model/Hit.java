package cz.nyoncode.stopar.core.model;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.util.Chars;
import cz.nyoncode.stopar.core.util.Texts;

/** One match rendered as a short snippet. Built on demand for the grid and the export. */
@Immutable
public final class Hit {

    private static final int CONTEXT_CHARS = 60;

    private final String location;
    private final String preview;
    private final int previewMatchStart;
    private final int previewMatchLength;

    public Hit(String location, String preview, int previewMatchStart, int previewMatchLength) {
        this.location = location;
        this.preview = preview;
        this.previewMatchStart = previewMatchStart;
        this.previewMatchLength = previewMatchLength;
    }

    public String location() {
        return location;
    }

    /** Context snippet with white space collapsed, trimmed with ellipses. */
    public String preview() {
        return preview;
    }

    /** Index of the match inside {@link #preview()}, or -1 if not representable. */
    public int previewMatchStart() {
        return previewMatchStart;
    }

    public int previewMatchLength() {
        return previewMatchLength;
    }

    /** The preview with the match wrapped in guillemets, for CSV and XLSX export. */
    public String previewMarked() {
        if (previewMatchStart < 0 || previewMatchStart + previewMatchLength > preview.length()) {
            return preview;
        }
        return preview.substring(0, previewMatchStart)
                + "«" + preview.substring(previewMatchStart, previewMatchStart + previewMatchLength) + "»"
                + preview.substring(previewMatchStart + previewMatchLength);
    }

    /**
     * Builds the grid preview: about 60 characters of context either side, runs of white space
     * collapsed to one space, ellipses where the text was cut. The highlight offsets are recomputed
     * as the snippet is built, so they survive the collapsing.
     */
    public static Hit build(String location, String text, MatchSpan span) {
        int from = Math.max(0, span.start() - CONTEXT_CHARS);
        int to = Math.min(text.length(), span.end() + CONTEXT_CHARS);

        StringBuilder sb = new StringBuilder(Math.max(0, to - from) + 2);
        int highlightStart = -1;
        int highlightEnd = -1;
        boolean previousWasSpace = false;

        for (int i = from; i < to; i++) {
            if (i == span.start()) {
                highlightStart = sb.length();
            }
            if (i == span.end()) {
                highlightEnd = sb.length();
            }
            char c = text.charAt(i);
            if (Chars.isWhiteSpace(c) || Chars.isControl(c)) {
                if (!previousWasSpace) {
                    sb.append(' ');
                    previousWasSpace = true;
                }
                continue;
            }
            previousWasSpace = false;
            sb.append(c);
        }

        String snippet = sb.toString();
        if (highlightStart < 0) {
            highlightStart = 0;
        }
        if (highlightEnd < 0) {
            highlightEnd = snippet.length();
        }

        int leading = snippet.length() - Texts.trimStart(snippet).length();
        snippet = Texts.trim(snippet);
        highlightStart = Math.max(0, highlightStart - leading);
        highlightEnd = Math.max(highlightStart, highlightEnd - leading);

        if (from > 0) {
            snippet = "…" + snippet;
            highlightStart++;
            highlightEnd++;
        }
        if (to < text.length()) {
            snippet += "…";
        }

        highlightStart = clamp(highlightStart, 0, snippet.length());
        highlightEnd = clamp(highlightEnd, highlightStart, snippet.length());
        return new Hit(location, snippet, highlightStart, highlightEnd - highlightStart);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
