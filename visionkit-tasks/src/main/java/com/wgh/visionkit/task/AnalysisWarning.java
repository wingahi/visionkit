package com.wgh.visionkit.task;

import java.util.Map;

/**
 * Non-fatal diagnostic produced while deriving parameters or running a task.
 *
 * @param code    stable machine-readable code, e.g. {@code PARAM_DERIVED_FROM_NOISE}
 * @param message human-readable explanation
 * @param frameId frame the warning belongs to, or {@code -1}
 * @param details optional values
 */
public record AnalysisWarning(String code, String message, long frameId,
                              Map<String, Object> details) {
    public AnalysisWarning {
        if (code == null || code.isBlank()) {
            code = "UNSPECIFIED";
        }
        details = details == null ? Map.of() : Map.copyOf(details);
    }

    public static AnalysisWarning of(String code, String message) {
        return new AnalysisWarning(code, message, -1, Map.of());
    }
}
