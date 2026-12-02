package com.wgh.visionkit.events;

import java.util.List;

/**
 * A stateful event rule. The engine calls {@link #onFrame(FrameObservation)}
 * once per frame and {@link #finish()} at end of stream. Built-in rules can be
 * disabled through {@link EventConfig.Builder#disableRules}; callers may add
 * their own through {@link EventEngine#register(EventRule)}.
 */
public interface EventRule {
    /** Stable rule id, reported in {@link Event#ruleIds()}. */
    String id();

    /** Event category produced by this rule. */
    EventType type();

    /** Evaluates one frame. Returned events may be point events; the engine merges spans. */
    List<Event> onFrame(FrameObservation observation);

    /** Called once at end of stream for summary events (peaks, interrupted tracks). */
    default List<Event> finish() {
        return List.of();
    }

    /** Clears per-stream state; the engine creates fresh rules per stream. */
    default void reset() {
    }
}
