package com.wgh.visionkit.math;

import com.wgh.visionkit.api.InvalidInputException;

/**
 * Constant-velocity Kalman filter over {@code [cx, cy, w, h, vx, vy, vw, vh]}.
 *
 * <p>The state and system matrices match the original implementation exactly;
 * the arithmetic is reorganised to use pre-allocated scratch buffers so that a
 * predict/update pair no longer allocates a dozen temporary matrices per track
 * per frame.</p>
 */
public final class KalmanFilter {
    private static final int N = 8;
    private static final int M = 4;

    private final double[] x;
    private final double[][] p;
    private final double[][] scratchA;
    private final double[][] scratchB;
    private final double[] scratchVector;
    private final double[][] measurementCovariance;
    private final double[][] gain;
    private final double[][] inverseScratch = new double[M][2 * M];

    public KalmanFilter(double[] initialState) {
        if (initialState == null || initialState.length != N) {
            throw new InvalidInputException("initialState must have 8 elements");
        }
        this.x = java.util.Arrays.copyOf(initialState, N);
        this.p = new double[N][N];
        for (int i = 0; i < N; i++) {
            p[i][i] = 10.0;
        }
        this.scratchA = new double[N][N];
        this.scratchB = new double[N][N];
        this.scratchVector = new double[N];
        this.measurementCovariance = new double[M][M];
        this.gain = new double[N][M];
    }

    public double[] predict() {
        for (int i = 0; i < M; i++) {
            x[i] += x[i + M];
        }
        // P = F P F^T + Q with F = [[I, I], [0, I]].
        // F P: top rows = P[i] + P[i+4], bottom rows = P[i+4].
        for (int i = 0; i < M; i++) {
            for (int j = 0; j < N; j++) {
                scratchA[i][j] = p[i][j] + p[i + M][j];
                scratchA[i + M][j] = p[i + M][j];
            }
        }
        // (F P) F^T: columns 0..3 = A[:,j] + A[:,j+4], columns 4..7 = A[:,j+4].
        for (int i = 0; i < N; i++) {
            for (int j = 0; j < M; j++) {
                scratchB[i][j] = scratchA[i][j] + scratchA[i][j + M];
                scratchB[i][j + M] = scratchA[i][j + M];
            }
        }
        for (int i = 0; i < N; i++) {
            System.arraycopy(scratchB[i], 0, p[i], 0, N);
        }
        for (int i = 0; i < M; i++) {
            p[i][i] += 1.0;
            p[i + M][i + M] += 10.0;
        }
        return java.util.Arrays.copyOf(x, N);
    }

    public double[] update(double[] measurement) {
        if (measurement == null || measurement.length != M) {
            throw new InvalidInputException("measurement must have 4 elements");
        }
        // y = z - Hx, with H selecting the first four states.
        for (int i = 0; i < M; i++) {
            scratchVector[i] = measurement[i] - x[i];
        }
        // S = H P H^T + R -> top-left 4x4 block plus R.
        for (int i = 0; i < M; i++) {
            for (int j = 0; j < M; j++) {
                measurementCovariance[i][j] = p[i][j];
            }
            measurementCovariance[i][i] += 1.0;
        }
        invert4(measurementCovariance, scratchA, inverseScratch);
        // K = P H^T S^-1 -> first four columns of P times the inverse.
        for (int i = 0; i < N; i++) {
            for (int j = 0; j < M; j++) {
                double sum = 0.0;
                for (int k = 0; k < M; k++) {
                    sum += p[i][k] * scratchA[k][j];
                }
                gain[i][j] = sum;
            }
        }
        for (int i = 0; i < N; i++) {
            double delta = 0.0;
            for (int k = 0; k < M; k++) {
                delta += gain[i][k] * scratchVector[k];
            }
            x[i] += delta;
        }
        // P = (I - K H) P = P - K (H P), with H P the first four rows of P.
        for (int i = 0; i < N; i++) {
            for (int j = 0; j < N; j++) {
                double sum = 0.0;
                for (int k = 0; k < M; k++) {
                    sum += gain[i][k] * p[k][j];
                }
                scratchB[i][j] = p[i][j] - sum;
            }
        }
        for (int i = 0; i < N; i++) {
            System.arraycopy(scratchB[i], 0, p[i], 0, N);
        }
        return java.util.Arrays.copyOf(x, N);
    }

    public double[] state() {
        return java.util.Arrays.copyOf(x, N);
    }

    public void setState(double[] state) {
        if (state == null || state.length != N) {
            throw new InvalidInputException("state must have 8 elements");
        }
        System.arraycopy(state, 0, x, 0, N);
    }

    public double[][] covariance() {
        double[][] copy = new double[N][N];
        for (int i = 0; i < N; i++) {
            copy[i] = java.util.Arrays.copyOf(p[i], N);
        }
        return copy;
    }

    /** Sum of the position variances, used as a scalar uncertainty gate. */
    public double positionVariance() {
        return p[0][0] + p[1][1];
    }

    /** Gauss-Jordan inverse of a 4x4 matrix using the supplied scratch space. */
    private static void invert4(double[][] a, double[][] out, double[][] m) {
        for (int i = 0; i < M; i++) {
            java.util.Arrays.fill(m[i], 0.0);
            for (int j = 0; j < M; j++) {
                m[i][j] = a[i][j];
            }
            m[i][M + i] = 1.0;
        }
        for (int col = 0; col < M; col++) {
            int pivot = col;
            for (int row = col + 1; row < M; row++) {
                if (Math.abs(m[row][col]) > Math.abs(m[pivot][col])) {
                    pivot = row;
                }
            }
            double[] tmp = m[col];
            m[col] = m[pivot];
            m[pivot] = tmp;
            double div = m[col][col];
            if (Math.abs(div) < 1e-12) {
                div = 1e-12;
            }
            for (int j = 0; j < 2 * M; j++) {
                m[col][j] /= div;
            }
            for (int row = 0; row < M; row++) {
                if (row == col) {
                    continue;
                }
                double factor = m[row][col];
                for (int j = 0; j < 2 * M; j++) {
                    m[row][j] -= factor * m[col][j];
                }
            }
        }
        for (int i = 0; i < M; i++) {
            for (int j = 0; j < M; j++) {
                out[i][j] = m[i][j + M];
            }
        }
    }
}
