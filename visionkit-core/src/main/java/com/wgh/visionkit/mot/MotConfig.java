package com.wgh.visionkit.mot;

import com.wgh.visionkit.api.InvalidInputException;

public record MotConfig(int maxAge, int minHits, float iouThreshold,
                        float lowScoreThreshold, boolean useByteTrack,
                        boolean useOcSort, int maxTracks) {
    public MotConfig {
        if (maxAge < 0 || minHits < 1 || maxTracks < 1) {
            throw new InvalidInputException("maxAge/minHits/maxTracks out of range");
        }
        if (iouThreshold < 0f || iouThreshold > 1f
                || lowScoreThreshold < 0f || lowScoreThreshold > 1f) {
            throw new InvalidInputException("thresholds must be in [0,1]");
        }
    }

    public static MotConfig defaults() {
        return new MotConfig(30, 3, 0.3f, 0.1f, true, false, 1024);
    }
}
