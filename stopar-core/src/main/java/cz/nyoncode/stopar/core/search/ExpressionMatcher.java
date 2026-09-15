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

    /**
     * The query as the text will be searched for it, when it is plain text: no expression, no wildcard,
     * nothing outside the Basic Multilingual Plane. Null otherwise. Most queries are plain text, and
     * finding them without the expression engine is several times faster.
     */
    private final char @Nullable [] literal;
    private final boolean caseSensitive;
    /** Whole-word queries still need the expression for the word edges; the literal only rules blocks out. */
    private final boolean literalIsWhole;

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
        this.caseSensitive = options.isCaseSensitive();
        this.literal = literalOf(options, fold, caseSensitive);
        this.literalIsWhole = !options.isWholeWord();
    }

    /**
     * The characters a plain query is matched against, each the way {@code Pattern} compares it:
     * as typed when case matters, as {@code toLowerCase(toUpperCase(c))} when it does not.
     */
    private static char @Nullable [] literalOf(SearchOptions options, boolean fold, boolean caseSensitive) {
        String query = fold ? Folding.fold(options.getQuery()).text() : options.getQuery();
        if (options.isUseRegex() || hasWildcard(query) || query.isEmpty()) {
            return null;
        }
        char[] chars = new char[query.length()];
        for (int i = 0; i < chars.length; i++) {
            char c = query.charAt(i);
            if (Character.isSurrogate(c)) {
                return null;
            }
            chars[i] = caseSensitive ? c : caseless(c);
        }
        return chars;
    }

    /** {@code Character.toLowerCase(Character.toUpperCase(c))}, from a table for ASCII. */
    private static char caseless(char c) {
        if (c < 128) {
            return c >= 'A' && c <= 'Z' ? (char) (c + 32) : c;
        }
        return (char) Character.toLowerCase(Character.toUpperCase((int) c));
    }

    /**
     * The first index at or after {@code from} where the literal starts, or -1. Case-insensitive, a text
     * character matches a query character when it is that character or folds to it — the test
     * {@code Pattern}'s own literal nodes apply, so both find exactly the same places.
     */
    private int findLiteral(String text, int from) {
        char[] query = literal;
        if (query == null) {
            return -1;
        }
        if (caseSensitive) {
            return text.indexOf(new String(query), from);
        }
        int last = text.length() - query.length;
        char first = query[0];
        outer:
        for (int i = from; i <= last; i++) {
            char c = text.charAt(i);
            if (c != first && caseless(c) != first) {
                continue;
            }
            for (int j = 1; j < query.length; j++) {
                char d = text.charAt(i + j);
                if (d != query[j] && caseless(d) != query[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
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
        if (fold && literal != null) {
            // Folded text first; the map back to the original only once there is something to map.
            search = Folding.foldedText(text);
            if (findLiteral(search, 0) < 0) {
                return result;
            }
            folded = Folding.fold(text);
        } else if (fold) {
            folded = Folding.fold(text);
            search = folded.text();
        }
        if (search.isEmpty()) {
            return result;
        }

        if (literal != null) {
            int index = findLiteral(search, 0);
            if (index < 0) {
                return result;
            }
            if (literalIsWhole && group == null) {
                while (index >= 0) {
                    result.add(new CapturedSpan(span(folded, index, literal.length), ""));
                    index = findLiteral(search, index + literal.length);
                }
                return result;
            }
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

                result.add(new CapturedSpan(span(folded, index, length), captured));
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

    /** A match in the searched text as a span of the original. */
    private static MatchSpan span(@Nullable Folding folded, int index, int length) {
        if (folded == null) {
            return new MatchSpan(index, length);
        }
        int start = folded.originalIndex(index);
        int stop = folded.originalIndex(Math.min(index + length, folded.mapLength() - 1));
        return new MatchSpan(start, Math.max(0, stop - start));
    }
}
