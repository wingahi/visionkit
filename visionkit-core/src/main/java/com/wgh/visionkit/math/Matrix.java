package com.wgh.visionkit.math;

import com.wgh.visionkit.api.InvalidInputException;

/** Stateless dense matrix helpers used by the algorithm implementations. */
public final class Matrix {
    private Matrix() {
    }

    public static double[][] copy(double[][] a) {
        requireRectangular(a);
        double[][] out = new double[a.length][];
        for (int i = 0; i < a.length; i++) {
            out[i] = java.util.Arrays.copyOf(a[i], a[i].length);
        }
        return out;
    }

    public static double[][] transpose(double[][] a) {
        requireRectangular(a);
        double[][] out = new double[a[0].length][a.length];
        for (int i = 0; i < a.length; i++) {
            for (int j = 0; j < a[0].length; j++) {
                out[j][i] = a[i][j];
            }
        }
        return out;
    }

    public static double[][] multiply(double[][] a, double[][] b) {
        requireRectangular(a);
        requireRectangular(b);
        if (a[0].length != b.length) {
            throw new InvalidInputException("matrix dimensions do not match");
        }
        double[][] out = new double[a.length][b[0].length];
        for (int i = 0; i < a.length; i++) {
            for (int k = 0; k < b.length; k++) {
                double aik = a[i][k];
                if (aik == 0.0) {
                    continue;
                }
                for (int j = 0; j < b[0].length; j++) {
                    out[i][j] += aik * b[k][j];
                }
            }
        }
        return out;
    }

    public static double[][] add(double[][] a, double[][] b) {
        return combine(a, b, 1.0);
    }

    public static double[][] subtract(double[][] a, double[][] b) {
        return combine(a, b, -1.0);
    }

    public static double[][] scale(double[][] a, double factor) {
        requireRectangular(a);
        double[][] out = new double[a.length][a[0].length];
        for (int i = 0; i < a.length; i++) {
            for (int j = 0; j < a[0].length; j++) {
                out[i][j] = a[i][j] * factor;
            }
        }
        return out;
    }

    public static double frobeniusNorm(double[][] a) {
        requireRectangular(a);
        double sum = 0.0;
        for (double[] row : a) {
            for (double v : row) {
                sum += v * v;
            }
        }
        return Math.sqrt(sum);
    }

    public static double maxAbs(double[][] a) {
        requireRectangular(a);
        double max = 0.0;
        for (double[] row : a) {
            for (double v : row) {
                max = Math.max(max, Math.abs(v));
            }
        }
        return max;
    }

    public static double[][] diagonal(double[] values) {
        if (values == null) {
            throw new InvalidInputException("values is null");
        }
        double[][] out = new double[values.length][values.length];
        for (int i = 0; i < values.length; i++) {
            out[i][i] = values[i];
        }
        return out;
    }

    public static double[][] softThreshold(double[][] a, double threshold) {
        requireRectangular(a);
        double[][] out = new double[a.length][a[0].length];
        for (int i = 0; i < a.length; i++) {
            for (int j = 0; j < a[0].length; j++) {
                out[i][j] = Math.signum(a[i][j]) * Math.max(Math.abs(a[i][j]) - threshold, 0.0);
            }
        }
        return out;
    }

    public static double[] softThreshold(double[] values, double threshold) {
        if (values == null) {
            throw new InvalidInputException("values is null");
        }
        double[] out = new double[values.length];
        for (int i = 0; i < values.length; i++) {
            out[i] = Math.signum(values[i]) * Math.max(Math.abs(values[i]) - threshold, 0.0);
        }
        return out;
    }

    private static double[][] combine(double[][] a, double[][] b, double factor) {
        requireRectangular(a);
        requireRectangular(b);
        if (a.length != b.length || a[0].length != b[0].length) {
            throw new InvalidInputException("matrix dimensions do not match");
        }
        double[][] out = new double[a.length][a[0].length];
        for (int i = 0; i < a.length; i++) {
            for (int j = 0; j < a[0].length; j++) {
                out[i][j] = a[i][j] + factor * b[i][j];
            }
        }
        return out;
    }

    private static void requireRectangular(double[][] a) {
        if (a == null || a.length == 0 || a[0] == null || a[0].length == 0) {
            throw new InvalidInputException("matrix is empty");
        }
        int cols = a[0].length;
        for (double[] row : a) {
            if (row == null || row.length != cols) {
                throw new InvalidInputException("matrix rows have different lengths");
            }
        }
    }
}
