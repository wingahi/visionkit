package com.wgh.visionkit.api;

public record Point2D(float x, float y) {
    public Point2D {
        if (Float.isNaN(x) || Float.isNaN(y)) {
            throw new InvalidInputException("Point contains NaN");
        }
    }
}
