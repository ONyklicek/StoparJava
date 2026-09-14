package cz.nyoncode.stopar.core.search;

import cz.nyoncode.stopar.core.model.MatchSpan;

import java.util.List;

/**
 * Anything the engine can run over a block of text: one expression, several typed terms, or a
 * composed query.
 */
public interface TextMatcher {

    /**
     * The matches in the text, in order.
     *
     * @throws QueryTooSlowException when the expression runs out of time on this text
     */
    List<MatchSpan> matches(String text);

    default boolean isMatch(String text) {
        return !matches(text).isEmpty();
    }
}
