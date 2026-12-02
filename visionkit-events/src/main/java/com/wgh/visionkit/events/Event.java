package com.wgh.visionkit.events;

import com.wgh.visionkit.api.InvalidInputException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One event produced by the event layer.
 *
 * @param eventId       stable identifier assigned by {@link EventEngine}
 * @param type          event category
 * @param startFrame    first frame of the event
 * @param endFrame      last frame of the event (equal to start for point events)
 * @param startTimeNanos timestamp of {@code startFrame}
 * @param endTimeNanos   timestamp of {@code endFrame}
 * @param trackIds      involved track ids
 * @param severity      severity
 * @param confidence    confidence in {@code [0,1]}
 * @param ruleIds       ids of the rules that fired
 * @param evidence      frame, region, mask and explainable attributes
 * @param notes         free-form explainable notes (zone id, peak count, angles)
 */
public record Event(String eventId, EventType type, long startFrame, long endFrame,
                    long startTimeNanos, long endTimeNanos, List<Integer> trackIds,
                    Severity severity, double confidence, List<String> ruleIds,
                    Evidence evidence, Map<String, String> notes) {
    public Event {
        if (type == null) {
            throw new InvalidInputException("event type is null");
        }
        if (endFrame < startFrame) {
            throw new InvalidInputException("event endFrame < startFrame");
        }
        if (Double.isNaN(confidence) || confidence < 0.0 || confidence > 1.0) {
            throw new InvalidInputException("confidence must be in [0,1]");
        }
        if (severity == null) {
            severity = Severity.INFO;
        }
        trackIds = trackIds == null ? List.of() : List.copyOf(trackIds);
        ruleIds = ruleIds == null ? List.of() : List.copyOf(ruleIds);
        notes = notes == null ? Map.of() : Map.copyOf(notes);
    }

    /** Creates an event without an id; the engine assigns one when it is emitted. */
    public static Event of(EventType type, long frameId, long timestampNanos,
                           List<Integer> trackIds, Severity severity, double confidence,
                           String ruleId, Evidence evidence, Map<String, String> notes) {
        return new Event(null, type, frameId, frameId, timestampNanos, timestampNanos,
                trackIds == null ? List.of() : new ArrayList<>(trackIds),
                severity, confidence, ruleId == null ? List.of() : List.of(ruleId),
                evidence, notes);
    }

    Event withId(String id) {
        return new Event(id, type, startFrame, endFrame, startTimeNanos, endTimeNanos,
                trackIds, severity, confidence, ruleIds, evidence, notes);
    }

    Event extendedTo(long frameId, long timestampNanos, double newConfidence,
                     List<Integer> newTrackIds, List<String> newRuleIds) {
        List<Integer> ids = new ArrayList<>(trackIds);
        for (Integer id : newTrackIds) {
            if (!ids.contains(id)) {
                ids.add(id);
            }
        }
        List<String> rules = new ArrayList<>(ruleIds);
        for (String rule : newRuleIds) {
            if (!rules.contains(rule)) {
                rules.add(rule);
            }
        }
        Map<String, String> mergedNotes = new LinkedHashMap<>(notes);
        mergedNotes.put("mergedFrames", Long.toString(frameId - startFrame + 1));
        return new Event(eventId, type, startFrame, Math.max(endFrame, frameId),
                startTimeNanos, Math.max(endTimeNanos, timestampNanos), ids,
                severity, Math.max(confidence, newConfidence), rules, evidence, mergedNotes);
    }
}
