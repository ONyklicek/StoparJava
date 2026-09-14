package cz.nyoncode.stopar.core.query;

/** What a sentence asks of its subject. Not every relation fits every subject; see {@link Sentence#relationsFor}. */
public enum Relation {
    CONTAINS,
    WHOLE_WORD,
    STARTS_WITH,
    ENDS_WITH,
    EXACT,
    ONE_OF,
    NOT_CONTAINS,

    ANY,
    IS,
    GREATER_THAN,
    LESS_THAN,
    BETWEEN
}
