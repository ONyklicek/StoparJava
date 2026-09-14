package cz.nyoncode.stopar.ui.dialog;

import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import java.util.ArrayList;
import java.util.List;

/** Markup parsing and line breaking for {@link RichText}, kept apart from painting so it can be tested. */
final class Wrapping {

    private static final String PENDING = "stopar.revalidatePending";

    /** How a run of text is set. */
    enum Style {
        PLAIN, BOLD, MONO
    }

    /** A run of text in one style. */
    static final class Span {
        final String text;
        final Style style;

        Span(String text, Style style) {
            this.text = text;
            this.style = style;
        }

        @Override
        public String toString() {
            return style + ":" + text;
        }
    }

    /** Measures a piece of text in a style. */
    interface Measure {
        int width(String text, Style style);
    }

    /** One word placed on a line. */
    static final class Piece {
        final String text;
        final Style style;
        final int x;

        Piece(String text, Style style, int x) {
            this.text = text;
            this.style = style;
            this.x = x;
        }
    }

    private Wrapping() {
    }

    /**
     * Reads the tiny markup of the help texts: {@code `mono`} and {@code **bold**}. Nothing else is
     * special, so asterisks and percent signs in the texts stay what they are.
     */
    static List<Span> parse(String markup) {
        List<Span> spans = new ArrayList<>();
        StringBuilder plain = new StringBuilder();
        int i = 0;
        while (i < markup.length()) {
            char c = markup.charAt(i);
            if (c == '`') {
                int close = markup.indexOf('`', i + 1);
                if (close > i) {
                    flush(spans, plain);
                    spans.add(new Span(markup.substring(i + 1, close), Style.MONO));
                    i = close + 1;
                    continue;
                }
            } else if (c == '*' && markup.startsWith("**", i)) {
                int close = markup.indexOf("**", i + 2);
                if (close > i + 2) {
                    flush(spans, plain);
                    spans.add(new Span(markup.substring(i + 2, close), Style.BOLD));
                    i = close + 2;
                    continue;
                }
            }
            plain.append(c);
            i++;
        }
        flush(spans, plain);
        return spans;
    }

    private static void flush(List<Span> spans, StringBuilder plain) {
        if (plain.length() > 0) {
            spans.add(new Span(plain.toString(), Style.PLAIN));
            plain.setLength(0);
        }
    }

    /**
     * Breaks the spans into lines no wider than the width. A line break in the text always breaks; a
     * word longer than the whole width gets a line of its own and sticks out rather than being cut.
     */
    static List<List<Piece>> lines(List<Span> spans, int width, Measure measure) {
        List<List<Piece>> lines = new ArrayList<>();
        List<Piece> line = new ArrayList<>();
        int x = 0;
        for (Span span : spans) {
            int start = 0;
            String text = span.text;
            while (start <= text.length() - 1) {
                char c = text.charAt(start);
                if (c == '\n') {
                    lines.add(line);
                    line = new ArrayList<>();
                    x = 0;
                    start++;
                    continue;
                }
                // a word with the spaces before it
                int end = start;
                while (end < text.length() && text.charAt(end) == ' ') {
                    end++;
                }
                while (end < text.length() && text.charAt(end) != ' ' && text.charAt(end) != '\n') {
                    end++;
                }
                String word = text.substring(start, end);
                int w = measure.width(word, span.style);
                if (x > 0 && x + w > width) {
                    lines.add(line);
                    line = new ArrayList<>();
                    x = 0;
                    word = stripLeadingSpaces(word);
                    w = measure.width(word, span.style);
                } else if (x == 0 && !lines.isEmpty()) {
                    word = stripLeadingSpaces(word);
                    w = measure.width(word, span.style);
                }
                if (!word.isEmpty()) {
                    line.add(new Piece(word, span.style, x));
                    x += w;
                }
                start = end;
            }
        }
        lines.add(line);
        return lines;
    }

    private static String stripLeadingSpaces(String word) {
        int i = 0;
        while (i < word.length() && word.charAt(i) == ' ') {
            i++;
        }
        return word.substring(i);
    }

    /** Revalidates once the current event is over; repeated calls before then collapse into one. */
    static void revalidateLater(JComponent component) {
        if (Boolean.TRUE.equals(component.getClientProperty(PENDING))) {
            return;
        }
        component.putClientProperty(PENDING, Boolean.TRUE);
        SwingUtilities.invokeLater(() -> {
            component.putClientProperty(PENDING, null);
            component.revalidate();
            component.repaint();
        });
    }
}
