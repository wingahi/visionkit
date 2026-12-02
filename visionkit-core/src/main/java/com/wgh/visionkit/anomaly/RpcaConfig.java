package com.wgh.visionkit.anomaly;

import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.api.LinearAlgebraBackend;

/**
 * RPCA configuration.
 *
 * @param tileSize        side length in pixels of the square tiles decomposed independently
 * @param lambda          sparsity weight; a value {@code <= 0} means the standard
 *                        {@code 1 / sqrt(max(rows, cols))} heuristic
 * @param maxIterations   maximum ALM iterations per tile
 * @param tolerance       relative Frobenius residual for convergence
 * @param threshold       absolute sparse-component magnitude that marks a defect pixel
 * @param minDefectArea   connected-component area filter for defects
 * @param linearAlgebra   SVD backend selection
 */
public record RpcaConfig(int tileSize, double lambda, int maxIterations,
                         double tolerance, double threshold, int minDefectArea,
                         LinearAlgebraBackend linearAlgebra) {
    public RpcaConfig {
        if (tileSize < 2) {
            throw new InvalidInputException("tileSize must be >= 2");
        }
        if (Double.isNaN(lambda) || Double.isInfinite(lambda)) {
            throw new InvalidInputException("lambda must be finite");
        }
        if (maxIterations < 1) {
            throw new InvalidInputException("maxIterations must be >= 1");
        }
        if (Double.isNaN(tolerance) || tolerance <= 0.0) {
            throw new InvalidInputException("tolerance must be positive");
        }
        if (Double.isNaN(threshold) || threshold <= 0.0) {
            throw new InvalidInputException("threshold must be positive");
        }
        if (minDefectArea < 0) {
            throw new InvalidInputException("minDefectArea must be >= 0");
        }
        if (linearAlgebra == null) {
            throw new InvalidInputException("linearAlgebra is null");
        }
    }

    public static RpcaConfig defaults() {
        return new RpcaConfig(32, -1.0, 200, 1e-7, 10.0, 10, LinearAlgebraBackend.PURE_JAVA);
    }
}
