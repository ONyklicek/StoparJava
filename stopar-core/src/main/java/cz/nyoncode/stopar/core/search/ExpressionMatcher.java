package cz.nyoncode.stopar.core.search;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.annotation.ThreadSafe;
import cz.nyoncode.stopar.core.model.MatchSpan;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Turns the user's query into a single expression and reports matches as offsets into the
 * <em>original</em> text, even when diacritics are folded away.
 */
@ThreadSafe
public final class ExpressionMatcher implements TextMatcher {

    private static final long TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(5);

    /**
     * A wildcard stops at the end of a line. A block handed to the search is up to 64 kB, and one
     * "anything" across the whole of it would answer with a passage nobody can read.
     */
    private static final String ONE_CHARACTER = "[^\\r\\n]";

    private final Pattern pattern;
    private final boolean fold;

    public ExpressionMatcher(SearchOptions options) {
        this(options, false);
    }

    /**
     * @param nameMask whether a query with wildcards in it describes a whole file name. Only the
     *                 file-name mode says yes: there {@code faktura*2026*.pdf} means a .pdf. Inside a
     *                 document the same query reads as "faktura, then a bit further along 2026".
     * @throws PatternSyntaxException when the expression is not valid; call {@link #validate} first
     */
    public ExpressionMatcher(SearchOptions options, boolean nameMask) {
        this.fold = options.isIgnoreDiacritics();
        int flags = Regexes.BASE_FLAGS;
        if (!options.isCaseSensitive()) {
            flags |= Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
        }
        this.pattern = Pattern.compile(buildPattern(options, nameMask, fold), flags);
    }

    /**
     * Validates the query before a run starts, so the error can be shown at the input instead of in a
     * message box. Returns null when the query is usable.
     */
    public static @Nullable String validate(SearchOptions options, boolean nameMask) {
        if (options.getQuery().isEmpty()) {
            return "Zadejte hledaný výraz.";
        }
        try {
            Pattern.compile(buildPattern(options, nameMask, options.isIgnoreDiacritics()), Regexes.BASE_FLAGS);
            return null;
        } catch (PatternSyntaxException e) {
            return "Neplatný regulární výraz: " + describe(e);
        }
    }

    public static @Nullable String validate(SearchOptions options) {
        return validate(options, false);
    }

    private static String describe(PatternSyntaxException e) {
        String description = e.getDescription();
        return description == null || description.isEmpty() ? String.valueOf(e.getMessage()).split("\n")[0] : description;
    }

    private static String buildPattern(SearchOptions options, boolean nameMask, boolean fold) {
        String query = fold ? Folding.fold(options.getQuery()).text() : options.getQuery();

        String core;
        if (options.isUseRegex()) {
            core = query;
        } else if (hasWildcard(query)) {
            core = wildcardToRegex(query, nameMask);
        } else {
            core = Regexes.escape(query);
        }
        return options.isWholeWord() ? "(?<![\\w])(?:" + core + ")(?![\\w])" : core;
    }

    /**
     * The characters that stand for something else in a typed query. The star and the question mark
     * are the ones Windows uses; the percent sign is the one accounting and order systems use.
     */
    public static boolean isWildcard(char c) {
        return c == '*' || c == '%' || c == '?';
    }

    public static boolean hasWildcard(String query) {
        for (int i = 0; i < query.length(); i++) {
            if (isWildcard(query.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    /** Stands for any run of characters, as against {@code ?}, which is exactly one. */
    private static boolean isRun(char c) {
        return c == '*' || c == '%';
    }

    /**
     * A mask such as {@code faktura*2026*.pdf}: {@code *} and {@code %} stand for any run of characters,
     * {@code ?} for exactly one. A wildcard at the very beginning or end is dropped rather than written
     * out — it finds nothing extra but drags the mark across everything it covered. What is left in
     * its place is the anchor: a mask that begins with a letter begins the name.
     */
    private static String wildcardToRegex(String mask, boolean nameMask) {
        int start = 0;
        int end = mask.length();
        while (start < end && isRun(mask.charAt(start))) {
            start++;
        }
        while (end > start && isRun(mask.charAt(end - 1))) {
            end--;
        }

        // Nothing but wildcards: whatever there is, a line at a time.
        if (start == end) {
            return ONE_CHARACTER + "+";
        }

        StringBuilder sb = new StringBuilder(mask.length() * 4);
        if (nameMask && start == 0) {
            sb.append('^');
        }
        for (int i = start; i < end; i++) {
            char c = mask.charAt(i);
            if (isRun(c)) {
                // A run of them is still one "anything". Lazy, so faktura*2026 marks the nearest 2026.
                while (i + 1 < end && isRun(mask.charAt(i + 1))) {
                    i++;
                }
                sb.append(ONE_CHARACTER).append("*?");
            } else if (c == '?') {
                sb.append(ONE_CHARACTER);
            } else {
                sb.append(Regexes.escape(String.valueOf(c)));
            }
        }
        if (nameMask && end == mask.length()) {
            sb.append('$');
        }
        return sb.toString();
    }

    /**
     * Non-overlapping matches as spans into the text. Zero-length matches (a query like {@code .*})
     * are skipped, otherwise the scan would never advance.
     */
    @Override
    public List<MatchSpan> matches(String text) {
        List<MatchSpan> spans = new ArrayList<>();
        for (CapturedSpan captured : matches(text, null)) {
            spans.add(captured.span());
        }
        return spans;
    }

    /**
     * The same, plus what the named group caught in each match. "An amount over a hundred thousand"
     * cannot be written as an expression, so the expression finds the shape and the caller looks at
     * what came out of it.
     */
    public List<CapturedSpan> matches(String text, @Nullable String group) {
        List<CapturedSpan> result = new ArrayList<>();
        if (text.isEmpty()) {
            return result;
        }

        String search = text;
        Folding folded = null;
        if (fold) {
            folded = Folding.fold(text);
            search = folded.text();
        }
        if (search.isEmpty()) {
            return result;
        }

        Regexes.Deadline input = new Regexes.Deadline(search, System.nanoTime() + TIMEOUT_NANOS);
        Matcher m = pattern.matcher(input);
        int position = 0;
        try {
            while (position <= search.length()) {
                if (!m.find(position)) {
                    break;
                }
                int index = m.start();
                int length = m.end() - index;
                if (length == 0) {
                    position = index + 1;
                    continue;
                }

                String captured = "";
                if (group != null) {
                    try {
                        String value = m.group(group);
                        captured = value == null ? "" : value;
                    } catch (IllegalArgumentException e) {
                        captured = "";
                    }
                }

                if (folded == null) {
                    result.add(new CapturedSpan(new MatchSpan(index, length), captured));
                } else {
                    int start = folded.originalIndex(index);
                    int stop = folded.originalIndex(Math.min(index + length, folded.mapLength() - 1));
                    result.add(new CapturedSpan(new MatchSpan(start, Math.max(0, stop - start)), captured));
                }
                position = index + length;
            }
        } catch (Regexes.TimeUp e) {
            throw new QueryTooSlowException();
        } catch (StackOverflowError e) {
            // Java's backtracking recurses; a runaway expression on a long block ends here instead.
            throw new QueryTooSlowException();
        }
        return result;
    }
}
