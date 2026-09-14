package cz.nyoncode.stopar.core.search;

import cz.nyoncode.stopar.core.annotation.ThreadSafe;
import cz.nyoncode.stopar.core.model.MatchSpan;
import cz.nyoncode.stopar.core.query.Join;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Several terms at once — "faktura", "2026" and a surname — either all of which have to be found in
 * a file or any one of which is enough.
 *
 * <p>Each term keeps its own {@link ExpressionMatcher}, so every one is escaped, folded and bounded
 * exactly as a single typed term would be. Joining them with a pipe would do for <em>any</em> and
 * could not be made to do for <em>all</em>: that answer belongs to the file.
 */
@ThreadSafe
public final class TermMatcher implements WholeFileMatcher {

    private final List<ExpressionMatcher> terms;
    private final Join join;

    public TermMatcher(SearchOptions options, boolean nameMask) {
        List<ExpressionMatcher> list = new ArrayList<>();
        for (String term : options.termList()) {
            list.add(new ExpressionMatcher(options.forTerm(term), nameMask));
        }
        this.terms = Collections.unmodifiableList(list);
        this.join = options.getTermJoin();
    }

    /** How many terms are being looked for. */
    public int terms() {
        return terms.size();
    }

    @Override
    public boolean[] newTally() {
        return new boolean[terms.size()];
    }

    @Override
    public boolean holds(boolean[] tally) {
        if (terms.isEmpty()) {
            return false;
        }
        for (boolean found : tally) {
            if (join == Join.ALL && !found) {
                return false;
            }
            if (join == Join.ANY && found) {
                return true;
            }
        }
        return join == Join.ALL;
    }

    @Override
    public List<MatchSpan> matches(String text) {
        return matches(text, newTally());
    }

    /**
     * Everything any of the terms found here, in reading order, with the tally marked as it goes. Two
     * terms can land on the same characters — "fakt" and "faktura" do — and the overlap is merged.
     */
    @Override
    public List<MatchSpan> matches(String text, boolean[] tally) {
        List<MatchSpan> found = null;
        for (int i = 0; i < terms.size(); i++) {
            for (MatchSpan span : terms.get(i).matches(text)) {
                tally[i] = true;
                if (found == null) {
                    found = new ArrayList<>();
                }
                found.add(span);
            }
        }
        if (found == null) {
            return Collections.emptyList();
        }
        found.sort((a, b) -> a.start() != b.start() ? a.start() - b.start() : b.length() - a.length());
        return merge(found);
    }

    private static List<MatchSpan> merge(List<MatchSpan> spans) {
        List<MatchSpan> merged = new ArrayList<>(spans.size());
        for (MatchSpan span : spans) {
            if (!merged.isEmpty()) {
                MatchSpan last = merged.get(merged.size() - 1);
                int end = last.end();
                // Only a real overlap. Two matches that merely touch are two hits.
                if (span.start() < end) {
                    int reach = Math.max(end, span.end());
                    merged.set(merged.size() - 1, new MatchSpan(last.start(), reach - last.start()));
                    continue;
                }
            }
            merged.add(span);
        }
        return merged;
    }
}
