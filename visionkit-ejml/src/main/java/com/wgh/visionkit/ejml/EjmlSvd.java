package com.wgh.visionkit.ejml;

import com.wgh.visionkit.api.ErrorCode;
import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.api.VisionException;
import com.wgh.visionkit.math.Svd;

import java.lang.reflect.Method;
import java.util.Map;

/**
 * SVD backed by EJML's {@code SimpleMatrix}, accessed reflectively so the
 * module has no compile-time dependency on EJML.
 */
public final class EjmlSvd implements Svd {

    @Override
    public SvdResult decompose(double[][] matrix) {
        if (matrix == null || matrix.length == 0 || matrix[0] == null || matrix[0].length == 0) {
            throw new InvalidInputException("matrix is empty");
        }
        int rows = matrix.length;
        int cols = matrix[0].length;
        for (double[] row : matrix) {
            if (row == null || row.length != cols) {
                throw new InvalidInputException("matrix rows have different lengths");
            }
        }
        try {
            Class<?> simpleClass = Class.forName("org.ejml.simple.SimpleMatrix");
            Object simple = simpleClass.getConstructor(double[][].class).newInstance((Object) matrix);
            Object svd = invokeSvd(simpleClass, simple);
            Object u = svd.getClass().getMethod("getU").invoke(svd);
            Object w = svd.getClass().getMethod("getW").invoke(svd);
            Object v = svd.getClass().getMethod("getV").invoke(svd);

            int uCols = numCols(u);
            int vCols = numCols(v);
            int wRows = numRows(w);
            int wCols = numCols(w);
            int rank = Math.min(Math.min(rows, cols), Math.min(uCols, vCols));
            int singularCount = Math.min(rank, Math.max(wRows, wCols));
            double[] singular = new double[singularCount];
            for (int i = 0; i < singularCount; i++) {
                if (wRows == 1 && wCols > 1) {
                    singular[i] = get(w, 0, i);
                } else if (wCols == 1 && wRows > 1) {
                    singular[i] = get(w, i, 0);
                } else {
                    singular[i] = get(w, i, i);
                }
            }
            Integer[] order = new Integer[singularCount];
            for (int i = 0; i < singularCount; i++) {
                order[i] = i;
            }
            java.util.Arrays.sort(order, (a, b) -> Double.compare(singular[b], singular[a]));

            double[][] uOut = new double[rows][singularCount];
            double[] sOut = new double[singularCount];
            double[][] vtOut = new double[singularCount][cols];
            for (int j = 0; j < singularCount; j++) {
                int source = order[j];
                sOut[j] = singular[source];
                for (int i = 0; i < rows && i < numRows(u); i++) {
                    uOut[i][j] = get(u, i, source);
                }
                for (int i = 0; i < cols && i < numRows(v); i++) {
                    vtOut[j][i] = get(v, i, source);
                }
            }
            return new SvdResult(uOut, sOut, vtOut);
        } catch (Throwable t) {
            throw new VisionException(ErrorCode.OPTIONAL_BACKEND_FAILED,
                    "EJML SVD failed: " + t, Map.of("backend", "ejml"), true, t);
        }
    }

    private static Object invokeSvd(Class<?> simpleClass, Object simple) throws Exception {
        try {
            Method compact = simpleClass.getMethod("svd", boolean.class);
            return compact.invoke(simple, true);
        } catch (NoSuchMethodException ignored) {
            return simpleClass.getMethod("svd").invoke(simple);
        }
    }

    private static int numRows(Object matrix) throws Exception {
        return (Integer) matrix.getClass().getMethod("numRows").invoke(matrix);
    }

    private static int numCols(Object matrix) throws Exception {
        return (Integer) matrix.getClass().getMethod("numCols").invoke(matrix);
    }

    private static double get(Object matrix, int row, int col) throws Exception {
        return (Double) matrix.getClass().getMethod("get", int.class, int.class)
                .invoke(matrix, row, col);
    }
}
