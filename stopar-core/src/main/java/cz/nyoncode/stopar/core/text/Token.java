package cz.nyoncode.stopar.core.text;

import cz.nyoncode.stopar.core.annotation.Immutable;

/** A run of characters {@code [start, end)} of one kind. */
@Immutable
public final class Token {

    private final int start;
    private final int end;
    private final TokenKind kind;

    public Token(int start, int end, TokenKind kind) {
        this.start = start;
        this.end = end;
        this.kind = kind;
    }

    public int start() {
        return start;
    }

    public int end() {
        return end;
    }

    public TokenKind kind() {
        return kind;
    }

    @Override
    public String toString() {
        return kind + "[" + start + "," + end + ")";
    }
}
