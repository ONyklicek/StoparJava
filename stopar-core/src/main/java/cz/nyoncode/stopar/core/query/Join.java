package cz.nyoncode.stopar.core.query;

/** How the rows of a query, or several typed terms, are put together. */
public enum Join {
    /** Every row has to hold. This is the one a single expression cannot do. */
    ALL,
    /** Any one row is enough. */
    ANY
}
