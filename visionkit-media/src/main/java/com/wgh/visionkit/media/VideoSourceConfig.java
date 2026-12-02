package com.wgh.visionkit.media;

import com.wgh.visionkit.api.InvalidInputException;

import java.util.function.BooleanSupplier;

/**
 * Streaming limits for {@link MediaInputs#openVideo}.
 *
 * @param maxFrames  maximum number of frames emitted; must be positive
 * @param sampleRate emit one frame every {@code sampleRate} decoded frames
 * @param cancelled  polled before each decode; when it returns {@code true}
 *                   the sequence stops and {@link VideoFrameSequence#cancelled()}
 *                   becomes {@code true}
 */
public record VideoSourceConfig(int maxFrames, int sampleRate, BooleanSupplier cancelled) {
    public VideoSourceConfig {
        if (maxFrames < 1) {
            throw new InvalidInputException("maxFrames must be >= 1");
        }
        if (sampleRate < 1) {
            throw new InvalidInputException("sampleRate must be >= 1");
        }
        if (cancelled == null) {
            cancelled = () -> false;
        }
    }

    public static VideoSourceConfig defaults() {
        return new VideoSourceConfig(Integer.MAX_VALUE, 1, null);
    }

    public VideoSourceConfig withCancellation(BooleanSupplier supplier) {
        return new VideoSourceConfig(maxFrames, sampleRate, supplier);
    }
}
