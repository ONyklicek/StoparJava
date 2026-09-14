package cz.nyoncode.stopar.core.extract;

import cz.nyoncode.stopar.core.annotation.Nullable;

import java.io.IOException;

/**
 * A reader could not handle a file. The message is Czech and goes to the user as it is; the engine
 * turns this into a crude-scan retry where one makes sense and into a listed problem otherwise.
 */
public final class ExtractionFailedException extends IOException {

    private static final long serialVersionUID = 1L;

    private final boolean locked;

    public ExtractionFailedException(String message) {
        this(message, null, false);
    }

    public ExtractionFailedException(String message, @Nullable Throwable cause) {
        this(message, cause, false);
    }

    private ExtractionFailedException(String message, @Nullable Throwable cause, boolean locked) {
        super(message, cause);
        this.locked = locked;
    }

    /**
     * The document is locked with a password. Such a file is not retried with the crude scan: its
     * bytes are encrypted, and anything the scan dug out of them would be noise passing for hits.
     */
    public static ExtractionFailedException locked(String message, @Nullable Throwable cause) {
        return new ExtractionFailedException(message, cause, true);
    }

    public static ExtractionFailedException locked(String message) {
        return locked(message, null);
    }

    public boolean isLocked() {
        return locked;
    }
}
