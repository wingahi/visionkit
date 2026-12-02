package com.wgh.visionkit.flow;

import com.wgh.visionkit.api.InvalidInputException;

public record FlowConfig(int pyramidLevels, int windowSize,
                         int maxIterations, double epsilon) {
    public FlowConfig {
        if (pyramidLevels < 1) {
            throw new InvalidInputException("pyramidLevels must be >= 1");
        }
        if (windowSize < 3 || windowSize % 2 == 0) {
            throw new InvalidInputException("windowSize must be an odd number >= 3");
        }
        if (maxIterations < 1) {
            throw new InvalidInputException("maxIterations must be >= 1");
        }
        if (Double.isNaN(epsilon) || epsilon <= 0.0) {
            throw new InvalidInputException("epsilon must be positive");
        }
    }

    public static FlowConfig defaults() {
        return new FlowConfig(3, 15, 10, 1e-3);
    }
}
