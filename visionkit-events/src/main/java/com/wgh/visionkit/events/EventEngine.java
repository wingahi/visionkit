package com.wgh.visionkit.events;

import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.api.StateException;
import com.wgh.visionkit.api.ErrorCode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Stateful event engine.
 *
 * <p>Feed one {@link FrameObservation} per frame; the engine runs the registered
 * rules and merges their outputs. Built-in rules are enabled by default and can
 * be disabled through {@link EventConfig.Builder#disableRules}. Custom rules are
 * added with {@link #register(EventRule)} and participate in the same merging
 * and id assignment.</p>
 *
 * <p>A single engine is single-stream state. Use one engine per video and do
 * not share it between threads; the rule instances are mutable.</p>
 */
public final class EventEngine {
    private final EventConfig config;
    private final EventMerger merger;
    private final List<EventRule> rules = new ArrayList<>();
    private long nextEventId = 1;
    private boolean finished;

    public EventEngine(EventConfig config) {
        this.config = config == null ? EventConfig.defaults() : config;
        this.merger = new EventMerger(this.config.mergeGapFrames(),
                this.config.duplicateCooldownFrames());
        registerBuiltins(this.config);
    }

    public EventConfig config() {
        return config;
    }

    public List<EventRule> rules() {
        return List.copyOf(rules);
    }

    /**
     * Adds a custom rule. Rule ids must be unique so events remain explainable.
     */
    public EventEngine register(EventRule rule) {
        if (rule == null) {
            throw new InvalidInputException("rule is null");
        }
        if (rule.id() == null || rule.id().isBlank()) {
            throw new InvalidInputException("rule id is blank");
        }
        for (EventRule existing : rules) {
            if (existing.id().equals(rule.id())) {
                throw new InvalidInputException("duplicate rule id: " + rule.id());
            }
        }
        rules.add(rule);
        return this;
    }

    /** Runs all enabled rules for one frame and returns events closed by the merger. */
    public List<Event> accept(FrameObservation observation) {
        ensureOpen();
        if (observation == null) {
            throw new InvalidInputException("observation is null");
        }
        List<Event> produced = new ArrayList<>();
        for (EventRule rule : rules) {
            if (!config.isRuleEnabled(rule.id())) {
                continue;
            }
            produced.addAll(rule.onFrame(observation));
        }
        return name(merger.accept(produced, observation.frameId()));
    }

    /** Flushes open spans and final summary events. */
    public List<Event> finish() {
        ensureOpen();
        finished = true;
        List<Event> produced = new ArrayList<>();
        for (EventRule rule : rules) {
            if (config.isRuleEnabled(rule.id())) {
                produced.addAll(rule.finish());
            }
        }
        produced.addAll(merger.finish());
        return name(produced);
    }

    private void ensureOpen() {
        if (finished) {
            throw new StateException(ErrorCode.STATE_CLOSED, "event engine is finished");
        }
    }

    private List<Event> name(List<Event> events) {
        List<Event> named = new ArrayList<>(events.size());
        for (Event event : events) {
            named.add(event.eventId() == null
                    ? event.withId(String.format("EV-%05d", nextEventId++))
                    : event);
        }
        return named;
    }

    private void registerBuiltins(EventConfig config) {
        addIfEnabled(config, new ZoneRules.IntrusionRule(config));
        addIfEnabled(config, new ZoneRules.LoiteringRule(config));
        addIfEnabled(config, new ZoneRules.RegionOccupancyRule(config));
        addIfEnabled(config, new MotionRules.WrongWayRule(config));
        addIfEnabled(config, new MotionRules.DirectionChangeRule(config));
        addIfEnabled(config, new MotionRules.RunningRule(config));
        addIfEnabled(config, new MotionRules.SuddenStopRule(config));
        addIfEnabled(config, new MotionRules.SpeedAnomalyRule(config));
        addIfEnabled(config, new MotionRules.FallCandidateRule(config));
        addIfEnabled(config, new MotionRules.FollowingRule(config));
        addIfEnabled(config, new CameraRules.CameraShiftRule(config));
        addIfEnabled(config, new CameraRules.CameraShakeRule(config));
        addIfEnabled(config, new CameraRules.CameraObscuredRule(config));
        addIfEnabled(config, new CameraRules.SceneChangeRule(config));
        addIfEnabled(config, new ObjectRules.CrowdRule(config));
        addIfEnabled(config, new ObjectRules.AbandonedObjectRule(config));
        addIfEnabled(config, new ObjectRules.ObjectRemovedRule(config));
        addIfEnabled(config, new ObjectRules.ThrownObjectRule(config));
        addIfEnabled(config, new ObjectRules.SurfaceDefectRule(config));
        addIfEnabled(config, new TrackRules.TrackLifecycleRule(config));
        addIfEnabled(config, new TrackRules.OcclusionRule(config));
        addIfEnabled(config, new TrackRules.NoDetectionRule(config));
        addIfEnabled(config, new TrackRules.CountingRule(config));
    }

    private void addIfEnabled(EventConfig config, EventRule rule) {
        if (config.isRuleEnabled(rule.id())) {
            rules.add(rule);
        }
    }

    /** Rule ids registered by default; useful for diagnostics and docs. */
    public static Set<String> builtinRuleIds() {
        Set<String> ids = new HashSet<>();
        for (EventType type : EventType.values()) {
            ids.add(type.name());
        }
        return Set.copyOf(ids);
    }
}
