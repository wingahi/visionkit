package com.wgh.visionkit.api;

public record LineSegment(Point2D start, Point2D end, float thickness) {
    public LineSegment {
        if (start == null || end == null) {
            throw new InvalidInputException("line segment endpoints are null");
        }
        if (thickness <= 0f) {
            throw new InvalidInputException("line thickness must be positive");
        }
    }
}
