package com.wgh.visionkit.task;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Cooperative cancellation for long-running analyses. The token is polled
 * between decoded frames; a cancelled analysis returns the partial result with
 * a {@code CANCELLED} warning instead of throwing.
 */
public final class CancellationToken {
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private static final CancellationToken NONE = new CancellationToken();

    public static CancellationToken none() {
        return NONE;
    }

    public void cancel() {
        cancelled.set(true);
    }

    public boolean isCancelled() {
        return cancelled.get();
    }
}
