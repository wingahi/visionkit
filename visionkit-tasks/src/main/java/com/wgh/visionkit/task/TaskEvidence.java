package com.wgh.visionkit.task;

import com.wgh.visionkit.api.Rect;

import java.util.Map;

/**
 * Evidence emitted by a task: a frame, an optional region/mask and explainable
 * attributes ({@code kind} names the source capability, e.g. {@code layout-region},
 * {@code foreground-blob}, {@code rpca-defect}).
 */
public record TaskEvidence(long frameId, long timestampNanos, String kind, Rect region,
                           com.wgh.visionkit.api.Mask mask, Map<String, Object> attributes) {
    public TaskEvidence {
        if (kind == null || kind.isBlank()) {
            kind = "unknown";
        }
        attributes = attributes == null ? Map.of() : Map.copyOf(attributes);
    }
}
