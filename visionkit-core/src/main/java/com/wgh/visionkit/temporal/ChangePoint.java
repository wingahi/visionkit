package com.wgh.visionkit.temporal;

/**
 * A detected change.
 *
 * @param index     series index at which the new segment starts, in {@code [1, T-1]}
 * @param timestamp timestamp of that index
 * @param score     cost reduction obtained by splitting, relative to one segment
 *                  covering both sides; higher means a stronger change
 */
public record ChangePoint(int index, long timestamp, double score) {
}
