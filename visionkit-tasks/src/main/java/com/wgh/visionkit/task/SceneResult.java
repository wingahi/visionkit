package com.wgh.visionkit.task;

import com.wgh.visionkit.events.Event;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Business-oriented result of one scene call.
 *
 * <p>{@code conclusions} holds the scene-specific structured answer (counts,
 * groups, defect score, layout summary, ...). {@code events}, {@code evidence},
 * {@code paramsUsed}, {@code warnings} and {@code diagnostics} expose the
 * underlying facts so a caller can audit the conclusion. {@code capabilities}
 * lists the lower-level visionkit capabilities used, {@code upstreamRequirements}
 * states what must be true before the scene is meaningful, and
 * {@code limitations} records where the algorithm stops working.</p>
 */
public record SceneResult(String scene, SceneStatus status, Map<String, Object> conclusions,
                          List<Event> events, List<TaskEvidence> evidence,
                          Map<String, Object> paramsUsed, List<AnalysisWarning> warnings,
                          AnalysisDiagnostics diagnostics, List<String> capabilities,
                          List<String> upstreamRequirements, List<String> limitations) {
    public SceneResult {
        conclusions = conclusions == null ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(conclusions));
        events = events == null ? List.of() : List.copyOf(events);
        evidence = evidence == null ? List.of() : List.copyOf(evidence);
        paramsUsed = paramsUsed == null ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(paramsUsed));
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
        capabilities = capabilities == null ? List.of() : List.copyOf(capabilities);
        upstreamRequirements = upstreamRequirements == null ? List.of()
                : List.copyOf(upstreamRequirements);
        limitations = limitations == null ? List.of() : List.copyOf(limitations);
    }

    public static SceneResult of(String scene, SceneStatus status, AnalysisResult analysis,
                                 List<Event> events, Map<String, Object> conclusions,
                                 List<AnalysisWarning> extraWarnings,
                                 List<String> capabilities,
                                 List<String> upstreamRequirements,
                                 List<String> limitations) {
        Map<String, Object> params = new LinkedHashMap<>(analysis.paramsUsed());
        params.put("scene", scene);
        List<AnalysisWarning> mergedWarnings = new ArrayList<>(analysis.warnings());
        if (extraWarnings != null) {
            mergedWarnings.addAll(extraWarnings);
        }
        return new SceneResult(scene, status, conclusions, events, analysis.evidence(),
                params, mergedWarnings, analysis.diagnostics(), capabilities,
                upstreamRequirements, limitations);
    }

    public static SceneResult unsupported(String scene, String reason, List<String> capabilities,
                                          List<String> upstreamRequirements) {
        AnalysisDiagnostics diagnostics = new AnalysisDiagnostics(0, 0, 0L, 0L, "none", false,
                Map.of("scene", scene));
        List<AnalysisWarning> warnings = List.of(
                AnalysisWarning.of("UNSUPPORTED_INPUT", reason));
        return new SceneResult(scene, SceneStatus.UNSUPPORTED,
                Map.of("reason", reason), List.of(), List.of(), Map.of("scene", scene),
                warnings, diagnostics, capabilities, upstreamRequirements, List.of(reason));
    }

    public <T> T conclusion(String key, Class<T> type) {
        Object value = conclusions.get(key);
        return type.isInstance(value) ? type.cast(value) : null;
    }
}
