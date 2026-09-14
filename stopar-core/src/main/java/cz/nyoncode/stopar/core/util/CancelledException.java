package cz.nyoncode.stopar.core.util;

/** Thrown out of a long operation once its {@link CancellationToken} was cancelled. Never reported as a problem. */
public final class CancelledException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public CancelledException() {
        super("Operation cancelled", null, false, false);
    }
}
