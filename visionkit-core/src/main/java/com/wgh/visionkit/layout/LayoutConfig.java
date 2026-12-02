package com.wgh.visionkit.layout;

import com.wgh.visionkit.api.InvalidInputException;

public record LayoutConfig(float minRegionArea, float xyCutMinGap,
                           ReadingOrderMode readingOrderMode,
                           boolean detectTables, int maxRegions) {
    public LayoutConfig {
        if (minRegionArea < 0f || xyCutMinGap < 0f) {
            throw new InvalidInputException("areas/gaps must be >= 0");
        }
        if (readingOrderMode == null) {
            throw new InvalidInputException("readingOrderMode is null");
        }
        if (maxRegions <= 0) {
            throw new InvalidInputException("maxRegions must be positive");
        }
    }

    public static LayoutConfig defaults() {
        return new LayoutConfig(1f, 8f, ReadingOrderMode.XY_CUT, true, 4096);
    }
}
