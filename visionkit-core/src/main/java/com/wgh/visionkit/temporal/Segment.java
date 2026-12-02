package com.wgh.visionkit.temporal;

/**
 * A homogeneous segment.
 *
 * @param startIndex inclusive start index
 * @param endIndex   exclusive end index
 * @param score      homogeneity in {@code (0,1]}: {@code 1 / (1 + cost / length)},
 *                   higher is better
 */
public record Segment(int startIndex, int endIndex, double score) {
}
