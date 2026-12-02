package com.wgh.visionkit.temporal;

import com.wgh.visionkit.api.InsufficientDataException;
import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.api.ResourceLimitException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Pruned exact linear-time change-point detection (PELT).
 *
 * <p>The recursion is
 * {@code F(t) = min_{s <= t - minSegmentLength} F(s) + C(s, t) + penalty}
 * with {@code F(0) = -penalty}, followed by pruning of candidates that can no
 * longer improve any future cost. Backtracking yields the segment boundaries.</p>
 *
 * <p>Stateless and thread-safe.</p>
 */
public final class ChangePointDetector {

    public ChangePointResult detect(FeatureSeries series, ChangePointConfig config) {
        if (series == null) {
            throw new InvalidInputException("series is null");
        }
        if (config == null) {
            throw new InvalidInputException("config is null");
        }
        int length = series.length();
        int minSegment = config.minSegmentLength();
        if (length < 2 || length < 2 * minSegment) {
            throw new InsufficientDataException(
                    "series length " + length + " is too short for minSegmentLength " + minSegment);
        }
        CostFunction cost = CostFunctions.of(config.costModel(), series);
        double penalty = config.penalty();

        double[] best = new double[length + 1];
        int[] previous = new int[length + 1];
        Arrays.fill(best, Double.POSITIVE_INFINITY);
        Arrays.fill(previous, -1);
        best[0] = -penalty;

        List<Integer> candidates = new ArrayList<>();
        candidates.add(0);
        for (int t = 1; t <= length; t++) {
            double bestValue = Double.POSITIVE_INFINITY;
            int bestStart = -1;
            for (int s : candidates) {
                if (t - s < minSegment) {
                    continue;
                }
                double value = best[s] + cost.segmentCost(s, t);
                if (value < bestValue) {
                    bestValue = value;
                    bestStart = s;
                }
            }
            if (bestStart >= 0) {
                best[t] = bestValue + penalty;
                previous[t] = bestStart;
            }
            final int current = t;
            final double currentBest = best[t];
            candidates.removeIf(s -> s <= current - minSegment
                    && best[s] + cost.segmentCost(s, current) >= currentBest);
            if (best[t] < Double.POSITIVE_INFINITY) {
                candidates.add(t);
            }
        }

        List<Integer> boundaries = new ArrayList<>();
        int cursor = length;
        while (cursor > 0) {
            boundaries.add(cursor);
            if (previous[cursor] < 0) {
                throw new InsufficientDataException(
                        "no valid segmentation for minSegmentLength " + minSegment);
            }
            cursor = previous[cursor];
        }
        boundaries.add(0);
        Collections.reverse(boundaries);

        int changeCount = Math.max(0, boundaries.size() - 2);
        if (changeCount > config.maxChangePoints()) {
            throw new ResourceLimitException(
                    "change point count " + changeCount + " exceeds maxChangePoints "
                            + config.maxChangePoints());
        }

        List<ChangePoint> changePoints = new ArrayList<>(changeCount);
        for (int i = 1; i < boundaries.size() - 1; i++) {
            int boundary = boundaries.get(i);
            int left = boundaries.get(i - 1);
            int right = boundaries.get(i + 1);
            double gain = cost.segmentCost(left, right)
                    - cost.segmentCost(left, boundary)
                    - cost.segmentCost(boundary, right)
                    - penalty;
            changePoints.add(new ChangePoint(boundary, series.timestamp(boundary), Math.max(0.0, gain)));
        }

        List<Segment> segments = new ArrayList<>(boundaries.size() - 1);
        for (int i = 0; i < boundaries.size() - 1; i++) {
            int start = boundaries.get(i);
            int end = boundaries.get(i + 1);
            double segmentCost = cost.segmentCost(start, end);
            double score = 1.0 / (1.0 + segmentCost / Math.max(1, end - start));
            segments.add(new Segment(start, end, score));
        }
        return new ChangePointResult(changePoints, segments);
    }
}
