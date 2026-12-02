package com.wgh.visionkit.task;

import com.wgh.visionkit.api.Rect;

import java.util.List;
import java.util.Map;

/**
 * Frame-index aligned comparison of two videos. Each tick compares the
 * foreground occupancy of a 3x3 grid cell in A and B; a run of at least
 * {@code minRunTicks} with a count difference becomes one {@link RegionChange}.
 * This is region and count level alignment, not object identity matching.
 */
public record TemporalCompareResult(String mode, int ticks, List<RegionChange> changes,
                                    Map<String, Object> counts,
                                    Map<String, Object> paramsUsed,
                                    List<AnalysisWarning> warnings,
                                    AnalysisDiagnostics diagnostics, String caveat) {
    public TemporalCompareResult {
        changes = changes == null ? List.of() : List.copyOf(changes);
        counts = counts == null ? Map.of() : Map.copyOf(counts);
        paramsUsed = paramsUsed == null ? Map.of() : Map.copyOf(paramsUsed);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }

    /**
     * One region that differs for a time interval.
     *
     * @param kind      {@code ADDED}, {@code REMOVED}
     * @param region    cell rectangle in pixels
     * @param startTick first aligned tick of the run
     * @param endTick   last aligned tick of the run (inclusive)
     */
    public record RegionChange(String kind, int cellX, int cellY, Rect region,
                               int startTick, int endTick, long startNanos, long endNanos,
                               int countA, int countB, double coverageA, double coverageB) {
    }
}
