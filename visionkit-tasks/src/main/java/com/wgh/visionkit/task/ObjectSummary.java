package com.wgh.visionkit.task;

import com.wgh.visionkit.api.Rect;

/**
 * Summary of one extracted object used by re-identification/comparison.
 *
 * @param objectId  blob index (image) or track id (video)
 * @param source    {@code image}, {@code A}, {@code B} or {@code video}
 * @param frameId   representative frame
 * @param bbox      object bounding box
 * @param areaRatio bbox area divided by frame area
 * @param aspect    bbox width / height
 */
public record ObjectSummary(int objectId, String source, long frameId, Rect bbox,
                            float areaRatio, float aspect) {
}
