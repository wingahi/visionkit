package com.wgh.visionkit.api;

import java.util.LinkedHashMap;
import java.util.Map;

public final class AlgorithmNotConvergedException extends VisionException {
    public AlgorithmNotConvergedException(String message, int iterations, double residual) {
        this(message, iterations, residual, Map.of());
    }

    public AlgorithmNotConvergedException(String message, int iterations, double residual,
                                          Map<String, Object> extraContext) {
        super(ErrorCode.ALGORITHM_NOT_CONVERGED, message,
                context(iterations, residual, extraContext), true, null);
    }

    private static Map<String, Object> context(int iterations, double residual,
                                               Map<String, Object> extra) {
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("iterations", iterations);
        context.put("residual", residual);
        if (extra != null) {
            context.putAll(extra);
        }
        return context;
    }
}
