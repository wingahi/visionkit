package com.wgh.visionkit.api;

import java.util.concurrent.Executor;

/**
 * Optional caller-provided parallelism. The library never creates threads and
 * never touches {@code ForkJoinPool.commonPool()}: when this object is absent
 * or carries a {@code null} executor, work stays on the calling thread.
 *
 * <p>The caller owns the executor lifecycle.</p>
 */
public record ParallelOptions(Executor executor, int maxParallelism) {
    public ParallelOptions {
        if (maxParallelism < 1) {
            throw new InvalidInputException("maxParallelism must be >= 1");
        }
    }

    /** Serial options: no executor, one worker. */
    public static ParallelOptions serial() {
        return new ParallelOptions(null, 1);
    }

    public boolean isParallel() {
        return executor != null && maxParallelism > 1;
    }
}
