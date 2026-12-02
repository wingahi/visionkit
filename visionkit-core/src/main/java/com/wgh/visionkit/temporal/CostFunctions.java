package com.wgh.visionkit.temporal;

import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.api.ResourceLimitException;

import java.util.Arrays;

/** Factory and implementations for the three cost models. */
public final class CostFunctions {
    private CostFunctions() {
    }

    public static CostFunction of(CostModel model, FeatureSeries series) {
        if (model == null || series == null) {
            throw new InvalidInputException("model/series is null");
        }
        return switch (model) {
            case L2 -> new L2Cost(series);
            case L1 -> new L1Cost(series);
            case RBF -> new RbfCost(series);
        };
    }

    /** Squared error around the segment mean; O(1) query through prefix sums. */
    private static final class L2Cost implements CostFunction {
        private final double[][] prefix;
        private final double[][] prefixSquares;
        private final int dimension;

        private L2Cost(FeatureSeries series) {
            int length = series.length();
            this.dimension = series.dimension();
            this.prefix = new double[dimension][length + 1];
            this.prefixSquares = new double[dimension][length + 1];
            for (int d = 0; d < dimension; d++) {
                for (int t = 0; t < length; t++) {
                    double value = series.value(t, d);
                    prefix[d][t + 1] = prefix[d][t] + value;
                    prefixSquares[d][t + 1] = prefixSquares[d][t] + value * value;
                }
            }
        }

        @Override
        public double segmentCost(int startInclusive, int endExclusive) {
            int n = endExclusive - startInclusive;
            if (n <= 0) {
                return 0.0;
            }
            double total = 0.0;
            for (int d = 0; d < dimension; d++) {
                double sum = prefix[d][endExclusive] - prefix[d][startInclusive];
                double sumSq = prefixSquares[d][endExclusive] - prefixSquares[d][startInclusive];
                total += sumSq - sum * sum / n;
            }
            return Math.max(total, 0.0);
        }
    }

    /** Sum of absolute deviations from the per-dimension median. */
    private static final class L1Cost implements CostFunction {
        private final FeatureSeries series;

        private L1Cost(FeatureSeries series) {
            this.series = series;
        }

        @Override
        public double segmentCost(int startInclusive, int endExclusive) {
            int n = endExclusive - startInclusive;
            if (n <= 0) {
                return 0.0;
            }
            double total = 0.0;
            double[] buffer = new double[n];
            for (int d = 0; d < series.dimension(); d++) {
                for (int t = 0; t < n; t++) {
                    buffer[t] = series.value(startInclusive + t, d);
                }
                Arrays.sort(buffer);
                double median = (n % 2 == 1)
                        ? buffer[n / 2]
                        : 0.5 * (buffer[n / 2 - 1] + buffer[n / 2]);
                for (int t = 0; t < n; t++) {
                    total += Math.abs(buffer[t] - median);
                }
            }
            return total;
        }
    }

    /**
     * Kernel cost for the radial basis function kernel
     * {@code exp(-gamma * ||xi - xj||^2)}. The cost is the kernel discrepancy
     * between the segment and its empirical mean embedding.
     */
    private static final class RbfCost implements CostFunction {
        private static final int MAX_SERIES_LENGTH = 2000;
        private final double[][] prefix;
        private final double[] diagonal;

        private RbfCost(FeatureSeries series) {
            int length = series.length();
            if (length > MAX_SERIES_LENGTH) {
                throw new ResourceLimitException(
                        "RBF cost is O(T^2) in memory; series length " + length
                                + " exceeds " + MAX_SERIES_LENGTH);
            }
            double gamma = estimateGamma(series);
            double[][] kernel = new double[length][length];
            for (int i = 0; i < length; i++) {
                for (int j = 0; j < length; j++) {
                    kernel[i][j] = Math.exp(-gamma * squaredDistance(series, i, j));
                }
            }
            this.diagonal = new double[length];
            for (int i = 0; i < length; i++) {
                diagonal[i] = kernel[i][i];
            }
            this.prefix = new double[length + 1][length + 1];
            for (int i = 0; i < length; i++) {
                double rowSum = 0.0;
                for (int j = 0; j < length; j++) {
                    rowSum += kernel[i][j];
                    prefix[i + 1][j + 1] = prefix[i][j + 1] + rowSum;
                }
            }
        }

        @Override
        public double segmentCost(int startInclusive, int endExclusive) {
            int n = endExclusive - startInclusive;
            if (n <= 0) {
                return 0.0;
            }
            double sum = 0.0;
            for (int i = startInclusive; i < endExclusive; i++) {
                sum += diagonal[i];
            }
            double block = prefix[endExclusive][endExclusive]
                    - prefix[startInclusive][endExclusive]
                    - prefix[endExclusive][startInclusive]
                    + prefix[startInclusive][startInclusive];
            return Math.max(sum - block / n, 0.0);
        }

        private static double estimateGamma(FeatureSeries series) {
            int length = series.length();
            double[] distances = new double[length * (length - 1) / 2];
            int index = 0;
            for (int i = 0; i < length; i++) {
                for (int j = i + 1; j < length; j++) {
                    distances[index++] = squaredDistance(series, i, j);
                }
            }
            if (index == 0) {
                return 1.0;
            }
            Arrays.sort(distances);
            double median = distances[index / 2];
            return median > 1e-12 ? 1.0 / median : 1.0;
        }

        private static double squaredDistance(FeatureSeries series, int i, int j) {
            double sum = 0.0;
            for (int d = 0; d < series.dimension(); d++) {
                double diff = series.value(i, d) - series.value(j, d);
                sum += diff * diff;
            }
            return sum;
        }
    }
}
