package com.wgh.visionkit.task;

import com.wgh.visionkit.api.Rect;

import java.util.List;
import java.util.Map;

/**
 * Comparison of two inputs by appearance descriptors.
 *
 * <p>Matching is a greedy one-to-one assignment by descriptor similarity, not an
 * optimal assignment and not semantic identity. Pairs whose centre moves or
 * whose area changes beyond the thresholds are reported separately as
 * {@code movedOrDeformed}. For video pairs, per-event-type counts from both
 * analyses and the changed regions are included.</p>
 */
public record CompareResult(String mode, List<Pair> matched, List<Pair> movedOrDeformed,
                            List<ObjectSummary> onlyA, List<ObjectSummary> onlyB,
                            Map<String, Integer> countsA, Map<String, Integer> countsB,
                            Map<String, Integer> eventDelta, List<Rect> changeRegions,
                            Map<String, Object> paramsUsed, List<AnalysisWarning> warnings,
                            AnalysisDiagnostics diagnostics) {
    public static final String CAVEAT =
            "appearance similarity, not semantic identity; greedy matching is not optimal; "
                    + "illumination/viewpoint change and occlusion lower scores; no detector "
                    + "means objects come from saliency blobs";

    public CompareResult {
        matched = matched == null ? List.of() : List.copyOf(matched);
        movedOrDeformed = movedOrDeformed == null ? List.of() : List.copyOf(movedOrDeformed);
        onlyA = onlyA == null ? List.of() : List.copyOf(onlyA);
        onlyB = onlyB == null ? List.of() : List.copyOf(onlyB);
        countsA = countsA == null ? Map.of() : Map.copyOf(countsA);
        countsB = countsB == null ? Map.of() : Map.copyOf(countsB);
        eventDelta = eventDelta == null ? Map.of() : Map.copyOf(eventDelta);
        changeRegions = changeRegions == null ? List.of() : List.copyOf(changeRegions);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }

    /** A matched pair with its matching basis. */
    public record Pair(int idA, int idB, double similarity, double colorSimilarity,
                       double textureSimilarity, double shapeSimilarity, float centerShiftPx,
                       float areaChangeRatio, Rect regionA, Rect regionB) {
    }
}
