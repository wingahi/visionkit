package com.wgh.visionkit.task;

import java.util.Map;

/**
 * Runtime diagnostics for a task.
 *
 * @param framesDecoded       frames pulled from the media layer
 * @param framesProcessed     frames that reached the algorithms
 * @param elapsedMillis       wall-clock duration
 * @param peakHeapDeltaBytes  approximate heap growth during the task
 * @param backend             backend actually used
 * @param cancelled           whether the cancellation token stopped the task
 * @param details             task-specific counters (segments, change points, ...)
 */
public record AnalysisDiagnostics(int framesDecoded, int framesProcessed, long elapsedMillis,
                                  long peakHeapDeltaBytes, String backend, boolean cancelled,
                                  Map<String, Object> details) {
    public AnalysisDiagnostics {
        details = details == null ? Map.of() : Map.copyOf(details);
    }
}
