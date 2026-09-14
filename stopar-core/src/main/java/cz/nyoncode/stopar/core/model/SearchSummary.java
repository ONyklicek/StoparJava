package cz.nyoncode.stopar.core.model;

import cz.nyoncode.stopar.core.annotation.Immutable;

/** The totals of one finished run. */
@Immutable
public final class SearchSummary {

    private final int filesScanned;
    private final int filesMatched;
    private final int errors;
    private final boolean cancelled;
    private final int filesTooBig;
    private final int filesTooSlow;

    public SearchSummary(int filesScanned, int filesMatched, int errors, boolean cancelled,
                         int filesTooBig, int filesTooSlow) {
        this.filesScanned = filesScanned;
        this.filesMatched = filesMatched;
        this.errors = errors;
        this.cancelled = cancelled;
        this.filesTooBig = filesTooBig;
        this.filesTooSlow = filesTooSlow;
    }

    public int filesScanned() {
        return filesScanned;
    }

    public int filesMatched() {
        return filesMatched;
    }

    /** Files that could not be read — a fault, as against the two counts below, which are settings. */
    public int errors() {
        return errors;
    }

    public boolean cancelled() {
        return cancelled;
    }

    /** Files (or archive entries) over the size limit. */
    public int filesTooBig() {
        return filesTooBig;
    }

    /** Files where the expression ran out of time. */
    public int filesTooSlow() {
        return filesTooSlow;
    }
}
