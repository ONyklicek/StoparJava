package cz.nyoncode.stopar.core.query;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.query.Nodes.AnchorKind;
import cz.nyoncode.stopar.core.query.Nodes.AnchorNode;
import cz.nyoncode.stopar.core.query.Nodes.RawNode;
import cz.nyoncode.stopar.core.query.Nodes.SequenceNode;

import java.util.Objects;

/**
 * A named thing with a recognisable form — an e-mail address, a phone number, a works order number.
 * These are data, not code: the list ships with a few and can be edited, and the query model knows
 * nothing about what is in it.
 */
@Immutable
public final class Shape {

    private final String name;
    private final String pattern;
    private final String example;
    private final boolean bounded;

    public Shape(String name, String pattern, String example) {
        this(name, pattern, example, true);
    }

    /** @param bounded whether the form has to sit between word edges; off for things with punctuation */
    public Shape(String name, String pattern, String example, boolean bounded) {
        this.name = name;
        this.pattern = pattern;
        this.example = example;
        this.bounded = bounded;
    }

    public String name() {
        return name;
    }

    public String pattern() {
        return pattern;
    }

    public String example() {
        return example;
    }

    public boolean bounded() {
        return bounded;
    }

    public Shape withName(String value) {
        return new Shape(value, pattern, example, bounded);
    }

    public Shape withPattern(String value) {
        return new Shape(name, value, example, bounded);
    }

    public Shape withExample(String value) {
        return new Shape(name, pattern, value, bounded);
    }

    public Shape withBounded(boolean value) {
        return new Shape(name, pattern, example, value);
    }

    public QueryNode build() {
        RawNode inner = new RawNode(pattern);
        if (!bounded) {
            return inner;
        }
        return new SequenceNode(new AnchorNode(AnchorKind.WORD_BOUNDARY), inner, new AnchorNode(AnchorKind.WORD_BOUNDARY));
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (!(o instanceof Shape)) {
            return false;
        }
        Shape other = (Shape) o;
        return bounded == other.bounded && name.equals(other.name) && pattern.equals(other.pattern)
                && example.equals(other.example);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, pattern, example, bounded);
    }

    @Override
    public String toString() {
        return name;
    }
}
