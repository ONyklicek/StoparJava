package cz.nyoncode.stopar.core.search;

import cz.nyoncode.stopar.core.query.Query;
import cz.nyoncode.stopar.core.query.QueryMatcher;

import java.util.List;

/** The matcher a search runs, built from its options; the preview and the log reader mark with the same one. */
public final class Matchers {

    private Matchers() {
    }

    /**
     * @param nameMask whether a query with wildcards describes a whole file name, as in the file-name
     *                 mode; for text inside a file always false
     */
    public static TextMatcher of(SearchOptions options, boolean nameMask) {
        List<String> terms = options.termList();
        Query composed = options.getComposed();
        if (composed != null && !composed.isEmpty()) {
            return new QueryMatcher(composed, options);
        }
        if (terms.size() > 1) {
            return new TermMatcher(options, nameMask);
        }
        return new ExpressionMatcher(options.forTerm(terms.size() == 1 ? terms.get(0) : options.getQuery()), nameMask);
    }
}
