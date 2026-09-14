package cz.nyoncode.stopar.core.extract;

import cz.nyoncode.stopar.core.annotation.Nullable;

import java.io.IOException;

/**
 * A reader could not handle a file. The message is Czech and goes to the user as it is; the engine
 * turns this into a crude-scan retry where one makes sense and into a listed problem otherwise.
 */
public final class ExtractionFailedException extends IOException {

    private static final long serialVersionUID = 1L;

    public ExtractionFailedException(String message) {
        super(message);
    }

    public ExtractionFailedException(String message, @Nullable Throwable cause) {
        super(message, cause);
    }
}
