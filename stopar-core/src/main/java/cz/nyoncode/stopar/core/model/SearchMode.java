package cz.nyoncode.stopar.core.model;

/** Where a query is looked for. */
public enum SearchMode {
    /** Only in file names; nothing is opened. */
    FILE_NAMES,
    /** Only inside the files. */
    CONTENT,
    BOTH
}
