package com.wgh.visionkit.math;

import com.wgh.visionkit.api.InvalidInputException;

/**
 * Pure-Java SVD based on Jacobi eigen-decomposition of A^T A.
 * Intended for the small matrices used by RPCA tiles; not a replacement for
 * a tuned numerical library on very large matrices.
 */
public final class PureJavaSvd implements Svd {
    private static final double EPS = 1e-10;

    @Override
    public SvdResult decompose(double[][] matrix) {
        if (matrix == null || matrix.length == 0 || matrix[0].length == 0) {
            throw new InvalidInputException("matrix is empty");
        }
        int m = matrix.length;
        int n = matrix[0].length;
        for (double[] row : matrix) {
            if (row.length != n) {
                throw new InvalidInputException("matrix rows have different lengths");
            }
        }
        if (m < n) {
            double[][] t = transpose(matrix);
            SvdResult r = decompose(t);
            return new SvdResult(transpose(r.vt()), r.s(), transpose(r.u()));
        }

        double[][] ata = new double[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = i; j < n; j++) {
                double sum = 0.0;
                for (int k = 0; k < m; k++) {
                    sum += matrix[k][i] * matrix[k][j];
                }
                ata[i][j] = sum;
                ata[j][i] = sum;
            }
        }

        JacobiResult eig = jacobi(ata);
        double[] values = eig.values;
        double[][] vectors = eig.vectors;
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
        }
        java.util.Arrays.sort(order, (a, b) -> Double.compare(values[b], values[a]));
        double[] s = new double[n];
        double[][] v = new double[n][n];
        for (int j = 0; j < n; j++) {
            s[j] = Math.sqrt(Math.max(0.0, values[order[j]]));
            for (int i = 0; i < n; i++) {
                v[i][j] = vectors[i][order[j]];
            }
        }

        double[][] u = new double[m][n];
        for (int j = 0; j < n; j++) {
            if (s[j] > EPS) {
                for (int i = 0; i < m; i++) {
                    double sum = 0.0;
                    for (int k = 0; k < n; k++) {
                        sum += matrix[i][k] * v[k][j];
                    }
                    u[i][j] = sum / s[j];
                }
            }
        }
        return new SvdResult(u, s, transpose(v));
    }

    private static double[][] transpose(double[][] a) {
        int m = a.length;
        int n = a[0].length;
        double[][] t = new double[n][m];
        for (int i = 0; i < m; i++) {
            for (int j = 0; j < n; j++) {
                t[j][i] = a[i][j];
            }
        }
        return t;
    }

    private static JacobiResult jacobi(double[][] input) {
        int n = input.length;
        double[][] a = new double[n][n];
        for (int i = 0; i < n; i++) {
            a[i] = java.util.Arrays.copyOf(input[i], n);
        }
        double[][] v = new double[n][n];
        for (int i = 0; i < n; i++) {
            v[i][i] = 1.0;
        }
        for (int sweep = 0; sweep < 100; sweep++) {
            double off = 0.0;
            for (int p = 0; p < n; p++) {
                for (int q = p + 1; q < n; q++) {
                    off += a[p][q] * a[p][q];
                }
            }
            if (off < EPS) {
                break;
            }
            for (int p = 0; p < n - 1; p++) {
                for (int q = p + 1; q < n; q++) {
                    if (Math.abs(a[p][q]) < EPS) {
                        continue;
                    }
                    double theta = (a[q][q] - a[p][p]) / (2.0 * a[p][q]);
                    double t = Math.signum(theta) / (Math.abs(theta) + Math.sqrt(theta * theta + 1.0));
                    if (theta == 0.0) {
                        t = 1.0;
                    }
                    double c = 1.0 / Math.sqrt(t * t + 1.0);
                    double s = t * c;
                    for (int k = 0; k < n; k++) {
                        double akp = a[k][p];
                        double akq = a[k][q];
                        a[k][p] = c * akp - s * akq;
                        a[k][q] = s * akp + c * akq;
                    }
                    for (int k = 0; k < n; k++) {
                        double apk = a[p][k];
                        double aqk = a[q][k];
                        a[p][k] = c * apk - s * aqk;
                        a[q][k] = s * apk + c * aqk;
                    }
                    for (int k = 0; k < n; k++) {
                        double vkp = v[k][p];
                        double vkq = v[k][q];
                        v[k][p] = c * vkp - s * vkq;
                        v[k][q] = s * vkp + c * vkq;
                    }
                }
            }
        }
        double[] values = new double[n];
        for (int i = 0; i < n; i++) {
            values[i] = a[i][i];
        }
        return new JacobiResult(values, v);
    }

    private record JacobiResult(double[] values, double[][] vectors) {
    }
}
