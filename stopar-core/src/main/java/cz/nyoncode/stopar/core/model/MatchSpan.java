package cz.nyoncode.stopar.core.model;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.annotation.Nullable;

/** Where one match sits in a piece of text. */
@Immutable
public final class MatchSpan {

    private final int start;
    private final int length;

    public MatchSpan(int start, int length) {
        this.start = start;
        this.length = length;
    }

    public int start() {
        return start;
    }

    public int length() {
        return length;
    }

    public int end() {
        return start + length;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof MatchSpan)) {
            return false;
        }
        MatchSpan other = (MatchSpan) o;
        return start == other.start && length == other.length;
    }

    @Override
    public int hashCode() {
        return 31 * start + length;
    }

    @Override
    public String toString() {
        return "MatchSpan[" + start + ", " + length + "]";
    }
}
