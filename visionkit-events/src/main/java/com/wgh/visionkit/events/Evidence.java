package com.wgh.visionkit.events;

import com.wgh.visionkit.api.Mask;
import com.wgh.visionkit.api.Rect;

import java.util.Map;

/**
 * Evidence attached to an event.
 *
 * @param frameId    representative frame (first frame of the event)
 * @param region     bounding region of the evidence, or {@code null}
 * @param mask       optional binary mask (foreground/defect), or {@code null}
 * @param attributes additional explainable values such as speed, angle, IoU
 */
public record Evidence(long frameId, Rect region, Mask mask, Map<String, Object> attributes) {
    public Evidence {
        attributes = attributes == null ? Map.of() : Map.copyOf(attributes);
    }
}
