package cz.nyoncode.stopar.core.preview;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.extract.TextReaders;
import cz.nyoncode.stopar.core.io.FileInput;
import cz.nyoncode.stopar.core.io.RandomInput;
import cz.nyoncode.stopar.core.model.MatchSpan;
import cz.nyoncode.stopar.core.search.Matchers;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.search.TextMatcher;
import cz.nyoncode.stopar.core.text.Pretty;
import cz.nyoncode.stopar.core.text.Syntax;
import cz.nyoncode.stopar.core.util.CancellationToken;
import cz.nyoncode.stopar.core.util.FileNames;

import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the lines around a match in a text file straight from the file, for a preview that looks like
 * the file. Only for formats whose locations are real line numbers: plain text, configuration, code,
 * logs and data XML. Everything else — a Word document, a web page with its tags stripped — keeps the
 * block-by-block preview.
 */
public final class Sources {

    /** A line longer than this is shown as a window around the match, not whole. */
    static final int LONG_LINE = 1200;

    /** How much of a long one-line XML or JSON is laid out around the match. */
    static final int LAYOUT_WINDOW = 6000;

    private static final Pattern LINE = Pattern.compile("Řádek (\\d+)");

    /** Where a member of a JSON object starts: after {, [ or a comma, a quoted key and its colon. */
    private static final Pattern JSON_MEMBER = Pattern.compile("[{,\\[]\\s*\"(?:[^\"\\\\]|\\\\.){0,200}\"\\s*:");

    private Sources() {
    }

    /** Whether files with this extension are shown as source lines. */
    public static boolean supports(String extension) {
        String lower = extension.toLowerCase(java.util.Locale.ROOT);
        return TextReaders.PLAIN.contains(lower) || TextReaders.XML.contains(lower);
    }

    /** The line a location names, or 0 when it names none (or one inside an archive). */
    static int lineOf(String location) {
        Matcher m = LINE.matcher(location);
        if (!m.matches()) {
            return 0;
        }
        try {
            return Integer.parseInt(m.group(1));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * The lines {@code radius} either side of the line a location names, with every match marked by
     * the search's own matcher. Null when the format is not line-based, the location is not a line,
     * or the file cannot be read now — the caller then falls back to the ordinary preview.
     */
    public static @Nullable SourceSlice read(String path, String location, SearchOptions options, int radius,
                                             CancellationToken token) {
        String extension = FileNames.lowerExtension(FileNames.name(path));
        int line = lineOf(location);
        if (!supports(extension) || line <= 0 || token.isCancelled()) {
            return null;
        }
        Syntax syntax = Syntax.forFileName(FileNames.name(path));
        boolean decodeEntities = TextReaders.XML.contains(extension);
        int first = Math.max(1, line - radius);
        int last = line + radius;

        Deque<String[]> kept = new ArrayDeque<>();
        int[] number = {0};
        boolean[] more = {false};
        try (RandomInput input = new FileInput(Paths.get(path))) {
            try {
                TextReaders.rawLines(input, text -> {
                    token.throwIfCancelled();
                    number[0]++;
                    if (number[0] > last) {
                        more[0] = true;
                        throw new Stop();
                    }
                    if (number[0] >= first) {
                        kept.addLast(new String[] {String.valueOf(number[0]), text});
                    }
                });
            } catch (Stop e) {
                // read as far as wanted
            }
        } catch (Exception | StackOverflowError e) {
            return null;
        }
        if (token.isCancelled() || number[0] < line) {
            return null;
        }

        TextMatcher matcher;
        try {
            matcher = Matchers.of(options, false);
        } catch (RuntimeException e) {
            matcher = text -> Collections.emptyList();
        }

        List<SourceSlice.Line> lines = new ArrayList<>();
        int target = 0;
        for (String[] pair : kept) {
            int n = Integer.parseInt(pair[0]);
            String text = decodeEntities && pair[1].indexOf('&') >= 0 ? decodeEntities(pair[1]) : pair[1];
            if (n == line && text.length() > LONG_LINE && (syntax == Syntax.XML || syntax == Syntax.JSON)) {
                return laidOut(syntax, text, n, matcher, more[0] || number[0] > n || first > 1);
            }
            if (n == line) {
                target = lines.size();
            }
            lines.add(line(n, text, matcher, n == line));
        }
        return new SourceSlice(syntax, lines, target, more[0] || first > 1, false, 0);
    }

    /** One line, cut to a window around its first match when it is too long to show whole. */
    private static SourceSlice.Line line(int number, String text, TextMatcher matcher, boolean target) {
        String shown = text;
        if (text.length() > LONG_LINE) {
            List<MatchSpan> all = safe(matcher, text);
            int at = target && !all.isEmpty() ? all.get(0).start() : 0;
            int from = Math.max(0, at - LONG_LINE / 3);
            int to = Math.min(text.length(), from + LONG_LINE);
            shown = (from > 0 ? "…" : "") + text.substring(from, to) + (to < text.length() ? "…" : "");
        }
        return new SourceSlice.Line(number, shown, safe(matcher, shown));
    }

    /** A window of a one-line export, laid out in lines as an editor would format it. */
    private static SourceSlice laidOut(Syntax syntax, String text, int number, TextMatcher matcher, boolean truncated) {
        List<MatchSpan> all = safe(matcher, text);
        int at = all.isEmpty() ? 0 : all.get(0).start();
        int from = Math.max(0, at - LAYOUT_WINDOW / 2);
        int to = Math.min(text.length(), from + LAYOUT_WINDOW);
        if (syntax == Syntax.XML) {
            // Start at a tag, so the first line is not half of one.
            int tag = text.lastIndexOf('<', at);
            int start = text.indexOf('<', from);
            from = start >= 0 && start <= Math.max(at, tag) ? start : from;
        } else if (from > 0) {
            // Start at a member of an object: cut anywhere else, the window could begin inside a string
            // and every quote after it would be read the wrong way round.
            Matcher member = JSON_MEMBER.matcher(text);
            if (member.find(from) && member.start() <= at) {
                from = member.start() + 1;
            }
        }
        List<String> laid = syntax == Syntax.XML ? Pretty.xml(text.substring(from, to)) : Pretty.json(text.substring(from, to));
        List<SourceSlice.Line> lines = new ArrayList<>(laid.size());
        int target = -1;
        for (String l : laid) {
            List<MatchSpan> matches = safe(matcher, l);
            if (target < 0 && !matches.isEmpty()) {
                target = lines.size();
            }
            lines.add(new SourceSlice.Line(0, l, matches));
        }
        return new SourceSlice(syntax, lines, Math.max(0, target), truncated || from > 0 || to < text.length(),
                true, number);
    }

    private static List<MatchSpan> safe(TextMatcher matcher, String text) {
        try {
            return matcher.matches(text);
        } catch (RuntimeException e) {
            return Collections.emptyList();
        }
    }

    private static String decodeEntities(String text) {
        return cz.nyoncode.stopar.core.extract.Extractors.decodeEntities(text);
    }

    /** Ends the read once the last wanted line is in. */
    private static final class Stop extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Stop() {
            super(null, null, false, false);
        }
    }
}
