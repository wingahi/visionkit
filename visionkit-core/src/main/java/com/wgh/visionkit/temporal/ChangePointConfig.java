package com.wgh.visionkit.temporal;

import com.wgh.visionkit.api.InvalidInputException;

public record ChangePointConfig(double penalty, int minSegmentLength,
                                CostModel costModel, int maxChangePoints) {
    public ChangePointConfig {
        if (Double.isNaN(penalty) || penalty < 0.0) {
            throw new InvalidInputException("penalty must be >= 0");
        }
        if (minSegmentLength < 1) {
            throw new InvalidInputException("minSegmentLength must be >= 1");
        }
        if (costModel == null) {
            throw new InvalidInputException("costModel is null");
        }
        if (maxChangePoints < 1) {
            throw new InvalidInputException("maxChangePoints must be >= 1");
        }
    }

    public static ChangePointConfig defaults() {
        return new ChangePointConfig(10.0, 2, CostModel.L2, 100);
    }
}
