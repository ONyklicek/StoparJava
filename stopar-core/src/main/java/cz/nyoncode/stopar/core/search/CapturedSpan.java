package cz.nyoncode.stopar.core.search;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.model.MatchSpan;

/** A match together with what one of its named groups caught, for the value tests. */
@Immutable
public final class CapturedSpan {

    private final MatchSpan span;
    private final String value;

    public CapturedSpan(MatchSpan span, String value) {
        this.span = span;
        this.value = value;
    }

    public MatchSpan span() {
        return span;
    }

    public String value() {
        return value;
    }
}
