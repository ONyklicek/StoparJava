package cz.nyoncode.stopar.core.query;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.query.Nodes.TextNode;
import cz.nyoncode.stopar.core.util.Texts;

/**
 * One line of a query: the sentence somebody chose, the subtree it stands for, and whether the line
 * has to <em>not</em> be found. The subtree is kept beside the sentence, because once somebody edits
 * the nodes it stops being the sentence.
 */
@NotThreadSafe
public final class QueryRow {

    private Sentence sentence = new Sentence();
    private @Nullable QueryNode node;
    private boolean negated;

    public static QueryRow from(Sentence sentence) {
        QueryRow row = new QueryRow();
        row.sentence = sentence;
        boolean not = sentence.getRelation() == Relation.NOT_CONTAINS;
        row.node = not ? new TextNode(Texts.trim(sentence.getValue())) : sentence.build();
        row.negated = not;
        return row;
    }

    public Sentence getSentence() {
        return sentence;
    }

    public void setSentence(Sentence sentence) {
        this.sentence = sentence;
    }

    /** What is actually searched for. */
    public @Nullable QueryNode getNode() {
        return node;
    }

    public void setNode(@Nullable QueryNode node) {
        this.node = node;
    }

    public boolean isNegated() {
        return negated;
    }

    public void setNegated(boolean negated) {
        this.negated = negated;
    }

    /** Whether the subtree is still the one the sentence would build. */
    public boolean readsAsSentence() {
        return negated ? sentence.getRelation() == Relation.NOT_CONTAINS : sentence.stillDescribes(node);
    }

    public boolean isEmpty() {
        return node == null || node.pattern().isEmpty();
    }

    public String describe() {
        if (readsAsSentence()) {
            return sentence.describe();
        }
        if (node == null) {
            return "";
        }
        return (negated ? "neobsahuje " : "") + node.describe();
    }
}
