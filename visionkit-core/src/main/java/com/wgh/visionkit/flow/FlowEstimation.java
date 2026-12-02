package com.wgh.visionkit.flow;

import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.api.Point2D;

import java.util.List;

/**
 * Detailed sparse-flow result.
 *
 * @param field   dense displacement container (queried pixels filled, zero elsewhere)
 * @param points  query points in the same order as the request
 * @param status  per-point quality, parallel to {@code points}
 */
public record FlowEstimation(FlowField field, List<Point2D> points, List<FlowStatus> status) {
    public FlowEstimation {
        points = List.copyOf(points);
        status = List.copyOf(status);
        if (points.size() != status.size()) {
            throw new InvalidInputException("points and status must have the same size");
        }
    }
}
