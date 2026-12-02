package com.wgh.visionkit.temporal;

/** Segment cost used by the change-point search. */
public interface CostFunction {
    /**
     * Cost of the half-open segment {@code [startInclusive, endExclusive)}.
     * Lower means the segment is more homogeneous.
     */
    double segmentCost(int startInclusive, int endExclusive);
}
