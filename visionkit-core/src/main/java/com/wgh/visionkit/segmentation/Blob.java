package com.wgh.visionkit.segmentation;

import com.wgh.visionkit.api.Point2D;
import com.wgh.visionkit.api.Rect;

public record Blob(Rect bbox, int area, Point2D centroid) {
}
