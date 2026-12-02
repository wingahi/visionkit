package com.wgh.visionkit.math;

import com.wgh.visionkit.api.InvalidInputException;

/** Stateless dense vector helpers. */
public final class Vector {
    private Vector() {
    }

    public static double dot(double[] a, double[] b) {
        requireSameLength(a, b);
        double sum = 0.0;
        for (int i = 0; i < a.length; i++) {
            sum += a[i] * b[i];
        }
        return sum;
    }

    public static double norm2(double[] a) {
        requireNotNull(a);
        double sum = 0.0;
        for (double v : a) {
            sum += v * v;
        }
        return Math.sqrt(sum);
    }

    public static double norm1(double[] a) {
        requireNotNull(a);
        double sum = 0.0;
        for (double v : a) {
            sum += Math.abs(v);
        }
        return sum;
    }

    public static double[] add(double[] a, double[] b) {
        requireSameLength(a, b);
        double[] out = new double[a.length];
        for (int i = 0; i < a.length; i++) {
            out[i] = a[i] + b[i];
        }
        return out;
    }

    public static double[] subtract(double[] a, double[] b) {
        requireSameLength(a, b);
        double[] out = new double[a.length];
        for (int i = 0; i < a.length; i++) {
            out[i] = a[i] - b[i];
        }
        return out;
    }

    public static double[] scale(double[] a, double factor) {
        requireNotNull(a);
        double[] out = new double[a.length];
        for (int i = 0; i < a.length; i++) {
            out[i] = a[i] * factor;
        }
        return out;
    }

    public static double mean(double[] a) {
        requireNotNull(a);
        if (a.length == 0) {
            throw new InvalidInputException("vector is empty");
        }
        double sum = 0.0;
        for (double v : a) {
            sum += v;
        }
        return sum / a.length;
    }

    private static void requireNotNull(double[] a) {
        if (a == null) {
            throw new InvalidInputException("vector is null");
        }
    }

    private static void requireSameLength(double[] a, double[] b) {
        requireNotNull(a);
        requireNotNull(b);
        if (a.length != b.length) {
            throw new InvalidInputException("vector lengths differ");
        }
    }
}
