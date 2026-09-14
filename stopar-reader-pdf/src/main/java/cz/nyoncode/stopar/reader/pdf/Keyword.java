package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.Immutable;

/**
 * A bare word or a delimiter the lexer found: {@code obj}, {@code Tj}, {@code [}, {@code <<}. The
 * delimiters are singletons, so they compare by identity; words compare by {@link #is}.
 */
@Immutable
final class Keyword {

    static final Keyword ARRAY_START = new Keyword("[");
    static final Keyword ARRAY_END = new Keyword("]");
    static final Keyword DICT_START = new Keyword("<<");
    static final Keyword DICT_END = new Keyword(">>");
    static final Keyword BRACE_START = new Keyword("{");
    static final Keyword BRACE_END = new Keyword("}");
    static final Keyword EOF = new Keyword("%%EOF-of-data");

    final String text;

    Keyword(String text) {
        this.text = text;
    }

    boolean is(String word) {
        return text.equals(word);
    }

    @Override
    public String toString() {
        return text;
    }
}
