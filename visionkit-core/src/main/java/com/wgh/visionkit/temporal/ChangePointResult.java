package com.wgh.visionkit.temporal;

import java.util.List;

public record ChangePointResult(List<ChangePoint> changePoints, List<Segment> segments) {
    public ChangePointResult {
        changePoints = List.copyOf(changePoints);
        segments = List.copyOf(segments);
    }
}
