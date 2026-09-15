package cz.nyoncode.stopar.core.model;

/** Where a run is. */
public enum ScanPhase {
    /**
     * Walking the tree and searching what it has found so far; the total is only what has been found yet.
     */
    ENUMERATING,
    SEARCHING,
    FINISHED,
    CANCELLED
}
