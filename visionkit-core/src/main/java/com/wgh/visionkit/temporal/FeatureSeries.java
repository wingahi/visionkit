package com.wgh.visionkit.temporal;

import com.wgh.visionkit.api.InvalidInputException;

/**
 * Immutable {@code T x D} feature series with one timestamp per row.
 *
 * <p>Values must be finite and all rows must share the same dimension.
 * Rows are returned as copies; the internal storage is never exposed.</p>
 */
public final class FeatureSeries {
    private final double[][] values;
    private final long[] timestamps;

    private FeatureSeries(double[][] values, long[] timestamps) {
        this.values = values;
        this.timestamps = timestamps;
    }

    public static FeatureSeries of(double[][] values, long[] timestamps) {
        if (values == null || values.length == 0) {
            throw new InvalidInputException("values is empty");
        }
        if (timestamps == null) {
            throw new InvalidInputException("timestamps is null");
        }
        if (timestamps.length != values.length) {
            throw new InvalidInputException("timestamps length must equal values length");
        }
        int dimension = values[0] == null ? 0 : values[0].length;
        if (dimension == 0) {
            throw new InvalidInputException("feature dimension must be positive");
        }
        double[][] copy = new double[values.length][dimension];
        for (int t = 0; t < values.length; t++) {
            double[] row = values[t];
            if (row == null || row.length != dimension) {
                throw new InvalidInputException("feature rows must share one dimension");
            }
            for (int d = 0; d < dimension; d++) {
                double v = row[d];
                if (Double.isNaN(v) || Double.isInfinite(v)) {
                    throw new InvalidInputException("feature values must be finite");
                }
                copy[t][d] = v;
            }
        }
        return new FeatureSeries(copy, java.util.Arrays.copyOf(timestamps, timestamps.length));
    }

    public int length() {
        return values.length;
    }

    public int dimension() {
        return values[0].length;
    }

    public long timestamp(int index) {
        if (index < 0 || index >= values.length) {
            throw new InvalidInputException("index out of bounds");
        }
        return timestamps[index];
    }

    public double[] row(int index) {
        if (index < 0 || index >= values.length) {
            throw new InvalidInputException("index out of bounds");
        }
        return java.util.Arrays.copyOf(values[index], values[index].length);
    }

    double value(int timeIndex, int dimension) {
        return values[timeIndex][dimension];
    }
}
