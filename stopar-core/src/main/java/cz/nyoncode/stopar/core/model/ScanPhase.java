package cz.nyoncode.stopar.core.model;

/** Where a run is. */
public enum ScanPhase {
    /** Walking the tree; the denominator is not known yet. */
    ENUMERATING,
    SEARCHING,
    FINISHED,
    CANCELLED
}
