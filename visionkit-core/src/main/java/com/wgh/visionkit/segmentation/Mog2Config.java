package com.wgh.visionkit.segmentation;

public record Mog2Config(int history, float varThreshold, boolean detectShadows,
                         float learningRate, int minBlobArea, int maxBlobArea,
                         boolean useGrabCutRefinement) {
    public Mog2Config {
        if (history <= 0) {
            throw new com.wgh.visionkit.api.InvalidInputException("history must be positive");
        }
        if (varThreshold <= 0f) {
            throw new com.wgh.visionkit.api.InvalidInputException("varThreshold must be positive");
        }
        if (learningRate <= 0f || learningRate > 1f) {
            throw new com.wgh.visionkit.api.InvalidInputException("learningRate must be in (0,1]");
        }
        if (minBlobArea < 0) {
            throw new com.wgh.visionkit.api.InvalidInputException("minBlobArea must be >= 0");
        }
        if (maxBlobArea != 0 && maxBlobArea < minBlobArea) {
            throw new com.wgh.visionkit.api.InvalidInputException("maxBlobArea must be >= minBlobArea");
        }
    }

    public static Mog2Config defaults() {
        return new Mog2Config(500, 16f, true, 0.01f, 20, 0, false);
    }
}
