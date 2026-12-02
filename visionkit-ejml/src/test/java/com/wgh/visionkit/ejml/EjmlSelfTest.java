package com.wgh.visionkit.ejml;

import com.wgh.visionkit.api.BackendPolicy;
import com.wgh.visionkit.api.ErrorCode;
import com.wgh.visionkit.api.LinearAlgebraBackend;
import com.wgh.visionkit.api.VisionException;
import com.wgh.visionkit.math.Svd;
import com.wgh.visionkit.spi.VisionBackends;

/** Self checks for the optional EJML backend. */
public final class EjmlSelfTest {
    private static int checks;

    private EjmlSelfTest() {
    }

    public static void main(String[] args) {
        EjmlBackend backend = new EjmlBackend();
        check("ejml".equals(backend.name()), "backend name");
        if (!backend.isAvailable()) {
            expect(ErrorCode.OPTIONAL_BACKEND_MISSING,
                    () -> VisionBackends.newLinearAlgebra(BackendPolicy.REQUIRE_NATIVE));
            check("pure-java".equals(
                    VisionBackends.newLinearAlgebra(BackendPolicy.PREFER_NATIVE).name()),
                    "prefer native falls back");
            expect(ErrorCode.OPTIONAL_BACKEND_FAILED,
                    () -> new EjmlSvd().decompose(new double[][]{{1, 2}, {3, 4}}));
        } else {
            double[][] matrix = {{1, 2, 3}, {4, 5, 6}, {7, 8, 10}, {2, 1, 0}};
            Svd.SvdResult result = new EjmlSvd().decompose(matrix);
            double error = 0;
            double norm = 0;
            for (int i = 0; i < matrix.length; i++) {
                for (int j = 0; j < matrix[0].length; j++) {
                    double sum = 0;
                    for (int k = 0; k < result.s().length; k++) {
                        sum += result.u()[i][k] * result.s()[k] * result.vt()[k][j];
                    }
                    error += (sum - matrix[i][j]) * (sum - matrix[i][j]);
                    norm += matrix[i][j] * matrix[i][j];
                }
            }
            check(Math.sqrt(error / norm) < 1e-8, "ejml svd reconstruction");
            check("ejml".equals(VisionBackends.resolveLinearAlgebra(
                    LinearAlgebraBackend.EJML).name()), "ejml resolved");
        }
        System.out.println("EJML SELF-CHECKS PASSED (" + checks + " assertions)");
    }

    private static void expect(ErrorCode code, Runnable action) {
        try {
            action.run();
            throw new AssertionError("expected " + code);
        } catch (VisionException e) {
            check(e.code() == code, "expected " + code + " got " + e.code());
        }
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
