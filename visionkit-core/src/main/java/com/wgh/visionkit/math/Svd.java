package com.wgh.visionkit.math;

public interface Svd {
    SvdResult decompose(double[][] matrix);

    record SvdResult(double[][] u, double[] s, double[][] vt) {
    }
}
