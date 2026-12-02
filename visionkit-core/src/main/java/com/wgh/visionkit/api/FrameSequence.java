package com.wgh.visionkit.api;

/**
 * Streaming frame source. The library never decodes video: callers decode with
 * their own stack and expose frames through this interface.
 *
 * <p>The buffer returned by {@link #current()} may be reused by the producer
 * after the next {@link #next()} call. Copy it with
 * {@link com.wgh.visionkit.image.ImageOps#copy(ImageFrame)} when it must outlive
 * the current iteration.</p>
 */
public interface FrameSequence extends AutoCloseable {
    /**
     * Advances to the next frame.
     *
     * @return {@code true} when {@link #current()} holds a new frame,
     *         {@code false} at end of stream
     */
    boolean next();

    /** Current frame view; invalidated by the next {@link #next()} call. */
    ImageFrame current();

    /** Frame rate, total frame count (-1 when unknown) and time base. */
    FrameMeta meta();

    @Override
    void close();
}
