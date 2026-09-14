package cz.nyoncode.stopar.core.query;

import cz.nyoncode.stopar.core.annotation.Immutable;

/** A relation with the words the menu shows for it; the words depend on the subject. */
@Immutable
public final class RelationOption {

    private final Relation relation;
    private final String label;

    public RelationOption(Relation relation, String label) {
        this.relation = relation;
        this.label = label;
    }

    public Relation relation() {
        return relation;
    }

    public String label() {
        return label;
    }

    @Override
    public String toString() {
        return label;
    }
}
