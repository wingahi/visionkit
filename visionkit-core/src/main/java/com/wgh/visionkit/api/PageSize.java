package com.wgh.visionkit.api;

public record PageSize(int width, int height) {
    public PageSize {
        if (width <= 0 || height <= 0) {
            throw new InvalidInputException("page size must be positive");
        }
    }
}
