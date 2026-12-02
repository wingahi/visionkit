package com.wgh.visionkit.task;

import com.wgh.visionkit.events.Event;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Generic task result. Capability-specific objects live in {@link #artifacts()}
 * under stable keys: {@code layout}, {@code segmentation}, {@code rpca},
 * {@code tracks}, {@code flow}, {@code changePoints}, {@code textParagraphs},
 * {@code reid}, {@code comparison}.
 */
public record AnalysisResult(String kind, List<Event> events, List<TaskEvidence> evidence,
                             Map<String, Object> paramsUsed, List<AnalysisWarning> warnings,
                             AnalysisDiagnostics diagnostics, Map<String, Object> artifacts) {
    public AnalysisResult {
        events = events == null ? List.of() : List.copyOf(events);
        evidence = evidence == null ? List.of() : List.copyOf(evidence);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
        Map<String, Object> ordered = new LinkedHashMap<>();
        if (paramsUsed != null) {
            ordered.putAll(paramsUsed);
        }
        paramsUsed = Collections.unmodifiableMap(ordered);
        artifacts = artifacts == null ? Map.of() : Map.copyOf(artifacts);
    }

    public <T> T artifact(String key, Class<T> type) {
        Object value = artifacts.get(key);
        return type.isInstance(value) ? type.cast(value) : null;
    }

    public List<Event> eventsOf(com.wgh.visionkit.events.EventType type) {
        List<Event> selected = new ArrayList<>();
        for (Event event : events) {
            if (event.type() == type) {
                selected.add(event);
            }
        }
        return selected;
    }
}
