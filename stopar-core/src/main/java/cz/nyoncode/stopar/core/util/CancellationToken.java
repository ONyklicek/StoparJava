package cz.nyoncode.stopar.core.util;

import cz.nyoncode.stopar.core.annotation.ThreadSafe;

import java.util.concurrent.atomic.AtomicBoolean;

/** Cooperative cancellation shared between the UI and long-running core operations. */
@ThreadSafe
public final class CancellationToken {

    private static final CancellationToken NONE = new CancellationToken();

    private final AtomicBoolean cancelled = new AtomicBoolean();

    /** A token nobody is ever going to cancel. */
    public static CancellationToken none() {
        return NONE;
    }

    public void cancel() {
        if (this != NONE) {
            cancelled.set(true);
        }
    }

    public boolean isCancelled() {
        return cancelled.get();
    }

    /** @throws CancelledException when cancellation was requested */
    public void throwIfCancelled() {
        if (cancelled.get()) {
            throw new CancelledException();
        }
    }
}
