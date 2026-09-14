package cz.nyoncode.stopar.core.model;

import cz.nyoncode.stopar.core.annotation.Immutable;

/** A snapshot pushed to the UI; the UI samples the latest one a few times per second. */
@Immutable
public final class ScanProgress {

    private final ScanPhase phase;
    private final int processed;
    private final int total;
    private final String currentFile;

    public ScanProgress(ScanPhase phase, int processed, int total, String currentFile) {
        this.phase = phase;
        this.processed = processed;
        this.total = total;
        this.currentFile = currentFile;
    }

    public ScanPhase phase() {
        return phase;
    }

    public int processed() {
        return processed;
    }

    public int total() {
        return total;
    }

    public String currentFile() {
        return currentFile;
    }

    public double percent() {
        return total > 0 ? Math.min(100.0, processed * 100.0 / total) : 0.0;
    }
}
