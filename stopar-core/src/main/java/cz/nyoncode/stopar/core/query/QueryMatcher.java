package cz.nyoncode.stopar.core.query;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.annotation.ThreadSafe;
import cz.nyoncode.stopar.core.model.MatchSpan;
import cz.nyoncode.stopar.core.search.CapturedSpan;
import cz.nyoncode.stopar.core.search.ExpressionMatcher;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.search.TextMatcher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Runs a {@link Query} over a block of text. Slots into the engine wherever a single expression used
 * to, so nothing above it has to know which of the two it got.
 */
@ThreadSafe
public final class QueryMatcher implements TextMatcher {

    @Immutable
    private static final class Line {
        final ExpressionMatcher matcher;
        final @Nullable ValueTest test;
        final boolean negated;

        Line(ExpressionMatcher matcher, @Nullable ValueTest test, boolean negated) {
            this.matcher = matcher;
            this.test = test;
            this.negated = negated;
        }
    }

    private final List<Line> lines = new ArrayList<>();
    private final Join join;

    public QueryMatcher(Query query, SearchOptions options) {
        this.join = query.getJoin();
        for (QueryRow row : query.getRows()) {
            QueryNode node = row.getNode();
            if (row.isEmpty() || node == null) {
                continue;
            }
            SearchOptions probe = new SearchOptions();
            probe.setQuery(node.pattern());
            probe.setUseRegex(true);
            probe.setCaseSensitive(options.isCaseSensitive());
            probe.setIgnoreDiacritics(options.isIgnoreDiacritics());
            lines.add(new Line(new ExpressionMatcher(probe), row.getSentence().test(), row.isNegated()));
        }
    }

    /** Whether anything was worth building. An empty query finds nothing, not everything. */
    public boolean isEmpty() {
        for (Line line : lines) {
            if (!line.negated) {
                return false;
            }
        }
        return true;
    }

    /**
     * The places worth highlighting, or nothing at all when the query does not hold. The forbidden rows
     * are checked first, because one of them ruling the text out saves running the rest.
     */
    @Override
    public List<MatchSpan> matches(String text) {
        if (lines.isEmpty()) {
            return Collections.emptyList();
        }
        for (Line line : lines) {
            if (line.negated && !hits(line, text).isEmpty()) {
                return Collections.emptyList();
            }
        }

        List<MatchSpan> found = new ArrayList<>();
        boolean anyWanted = false;
        for (Line line : lines) {
            if (line.negated) {
                continue;
            }
            anyWanted = true;
            List<MatchSpan> hits = hits(line, text);
            if (!hits.isEmpty()) {
                found.addAll(hits);
            } else if (join == Join.ALL) {
                return Collections.emptyList();
            }
        }
        if (!anyWanted || found.isEmpty()) {
            return Collections.emptyList();
        }
        // In document order, so the preview walks them the way the text reads.
        found.sort((a, b) -> a.start() != b.start() ? Integer.compare(a.start(), b.start()) : Integer.compare(a.length(), b.length()));
        return found;
    }

    /** One row against the text: find the shape, then let the comparison rule matches out. */
    private static List<MatchSpan> hits(Line line, String text) {
        List<MatchSpan> spans = new ArrayList<>();
        ValueTest test = line.test;
        for (CapturedSpan captured : line.matcher.matches(text, test == null ? null : test.group())) {
            if (test != null && !test.holds(captured.value())) {
                continue;
            }
            spans.add(captured.span());
        }
        return spans;
    }
}
