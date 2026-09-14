package cz.nyoncode.stopar.core.model;

import cz.nyoncode.stopar.core.annotation.Immutable;

/** A file or folder that could not be read, or was left unread. Never aborts the scan. */
@Immutable
public final class ScanError {

    private final String path;
    private final String reason;

    public ScanError(String path, String reason) {
        this.path = path;
        this.reason = reason;
    }

    public String path() {
        return path;
    }

    public String reason() {
        return reason;
    }

    @Override
    public String toString() {
        return path + ": " + reason;
    }
}
