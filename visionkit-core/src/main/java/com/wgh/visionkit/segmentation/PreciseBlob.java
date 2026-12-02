package com.wgh.visionkit.segmentation;

import com.wgh.visionkit.api.Point2D;
import com.wgh.visionkit.api.Rect;

/**
 * Blob geometry with sub-pixel measurements.
 *
 * @param bbox       half-open edge coordinates of the 0.5-coverage boundary
 * @param area       coverage-weighted area in pixels (not an integer count)
 * @param centroid   coverage-weighted centroid in pixel-centre coordinates
 * @param pixelCount number of pixels whose coverage is {@code >= 0.5}
 */
public record PreciseBlob(Rect bbox, double area, Point2D centroid, int pixelCount) {
}
