package com.wgh.visionkit.events;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Merges per-frame rule outputs into span events.
 *
 * <p>Events are grouped by {@code (type, trackIds, scope)}. Consecutive hits
 * within {@code mergeGapFrames} extend the open event instead of creating a new
 * one; a fresh event of the same key within {@code duplicateCooldownFrames} of a
 * closed event is suppressed to avoid flooding. Open events are closed when the
 * stream advances past the gap, or at {@link #finish()}.</p>
 */
final class EventMerger {
    private final int gapFrames;
    private final int cooldownFrames;
    private final Map<String, Event> open = new LinkedHashMap<>();
    private final Map<String, Long> lastClosed = new LinkedHashMap<>();

    EventMerger(int gapFrames, int cooldownFrames) {
        this.gapFrames = Math.max(0, gapFrames);
        this.cooldownFrames = Math.max(0, cooldownFrames);
    }

    List<Event> accept(List<Event> incoming, long frameId) {
        List<Event> emitted = new ArrayList<>();
        Iterator<Map.Entry<String, Event>> iterator = open.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, Event> entry = iterator.next();
            if (frameId - entry.getValue().endFrame() > gapFrames) {
                emitted.add(entry.getValue());
                lastClosed.put(entry.getKey(), entry.getValue().endFrame());
                iterator.remove();
            }
        }
        for (Event event : incoming) {
            String key = key(event);
            Event existing = open.get(key);
            if (existing != null && event.startFrame() - existing.endFrame() <= gapFrames) {
                open.put(key, existing.extendedTo(event.endFrame(), event.endTimeNanos(),
                        event.confidence(), event.trackIds(), event.ruleIds()));
                continue;
            }
            Long closedAt = lastClosed.get(key);
            if (closedAt != null && event.startFrame() - closedAt <= cooldownFrames) {
                // Duplicate within the cooldown: keep the already-closed evidence.
                continue;
            }
            open.put(key, event);
        }
        return emitted;
    }

    List<Event> finish() {
        List<Event> emitted = new ArrayList<>(open.values());
        open.clear();
        return emitted;
    }

    private static String key(Event event) {
        StringBuilder builder = new StringBuilder(event.type().name());
        List<Integer> ids = new ArrayList<>(event.trackIds());
        ids.sort(Integer::compareTo);
        builder.append('|').append(ids);
        builder.append('|').append(event.notes().getOrDefault("scope", ""));
        return builder.toString();
    }
}
