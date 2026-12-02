package com.wgh.visionkit.events;

import com.wgh.visionkit.api.Mask;
import com.wgh.visionkit.api.Point2D;
import com.wgh.visionkit.api.Track;
import com.wgh.visionkit.api.TrackState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Rules driven by named zones: intrusion, loitering and region occupancy. */
public final class ZoneRules {
    private ZoneRules() {
    }

    /** Entry of a confirmed track into a configured zone. */
    public static final class IntrusionRule implements EventRule {
        private final EventConfig config;
        private final Set<String> inside = new HashSet<>();

        public IntrusionRule(EventConfig config) {
            this.config = config;
        }

        @Override
        public String id() {
            return "intrusion";
        }

        @Override
        public EventType type() {
            return EventType.INTRUSION;
        }

        @Override
        public List<Event> onFrame(FrameObservation observation) {
            if (config.zones().isEmpty()) {
                return List.of();
            }
            List<Event> events = new ArrayList<>();
            for (Track track : observation.tracks()) {
                if (track.state() != TrackState.CONFIRMED) {
                    continue;
                }
                Point2D center = track.bbox().center();
                for (Zone zone : config.zones()) {
                    String key = zone.id() + "#" + track.trackId();
                    if (RuleSupport.inside(zone.rect(), center)) {
                        if (inside.add(key)) {
                            events.add(Event.of(EventType.INTRUSION, observation.frameId(),
                                    observation.timestampNanos(), List.of(track.trackId()),
                                    Severity.MEDIUM, 0.85, id(),
                                    RuleSupport.evidence(observation.frameId(), zone.rect(),
                                            observation.foreground(),
                                            Map.of("zone", zone.id(), "x", center.x(),
                                                    "y", center.y())),
                                    RuleSupport.scope(zone.id())));
                        }
                    } else {
                        inside.remove(key);
                    }
                }
            }
            inside.removeIf(key -> {
                int trackId = Integer.parseInt(key.substring(key.lastIndexOf('#') + 1));
                return RuleSupport.trackById(observation.tracks(), trackId) == null;
            });
            return events;
        }
    }

    /** A track that stays within a small radius longer than the configured dwell time. */
    public static final class LoiteringRule implements EventRule {
        private final EventConfig config;
        private final Map<Integer, Dwell> dwells = new HashMap<>();

        public LoiteringRule(EventConfig config) {
            this.config = config;
        }

        @Override
        public String id() {
            return "loitering";
        }

        @Override
        public EventType type() {
            return EventType.LOITERING;
        }

        @Override
        public List<Event> onFrame(FrameObservation observation) {
            List<Event> events = new ArrayList<>();
            for (Track track : observation.tracks()) {
                Point2D center = track.bbox().center();
                Dwell dwell = dwells.get(track.trackId());
                if (dwell == null) {
                    dwells.put(track.trackId(), new Dwell(center, observation.frameId()));
                    continue;
                }
                if (RuleSupport.distance(center, dwell.anchor) > config.dwellRadius()) {
                    dwell.anchor = center;
                    dwell.startFrame = observation.frameId();
                    continue;
                }
                long stayed = observation.frameId() - dwell.startFrame;
                if (stayed >= config.dwellFrames()) {
                    double confidence = Math.min(1.0, stayed / (2.0 * config.dwellFrames()));
                    events.add(Event.of(EventType.LOITERING, observation.frameId(),
                            observation.timestampNanos(), List.of(track.trackId()),
                            Severity.MEDIUM, confidence, id(),
                            RuleSupport.evidence(observation.frameId(), track.bbox(),
                                    observation.foreground(),
                                    Map.of("dwellFrames", stayed, "radius", config.dwellRadius())),
                            RuleSupport.scope("loitering")));
                }
            }
            return events;
        }

        private static final class Dwell {
            private Point2D anchor;
            private long startFrame;

            private Dwell(Point2D anchor, long startFrame) {
                this.anchor = anchor;
                this.startFrame = startFrame;
            }
        }
    }

    /** Foreground coverage inside a configured region crosses the occupancy/vacancy thresholds. */
    public static final class RegionOccupancyRule implements EventRule {
        private final EventConfig config;
        private final Map<String, Occupancy> states = new HashMap<>();

        public RegionOccupancyRule(EventConfig config) {
            this.config = config;
        }

        @Override
        public String id() {
            return "region-occupancy";
        }

        @Override
        public EventType type() {
            return EventType.REGION_OCCUPIED;
        }

        @Override
        public List<Event> onFrame(FrameObservation observation) {
            Mask foreground = observation.foreground();
            if (foreground == null) {
                return List.of();
            }
            List<Zone> regions = config.occupancyRegions().isEmpty()
                    ? config.zones() : config.occupancyRegions();
            if (regions.isEmpty()) {
                return List.of();
            }
            List<Event> events = new ArrayList<>();
            for (Zone zone : regions) {
                double coverage = RuleSupport.coverage(foreground, zone.rect());
                Occupancy state = states.computeIfAbsent(zone.id(), ignored -> new Occupancy());
                if (coverage >= config.occupiedCoverage()) {
                    state.vacantSince = -1;
                    if (state.occupiedSince < 0) {
                        state.occupiedSince = observation.frameId();
                    }
                    if (observation.frameId() - state.occupiedSince >= config.occupancyFrames()) {
                        double confidence = Math.min(1.0,
                                coverage / Math.max(0.01, config.occupiedCoverage()));
                        events.add(Event.of(EventType.REGION_OCCUPIED, observation.frameId(),
                                observation.timestampNanos(), List.of(), Severity.LOW, confidence,
                                id(), RuleSupport.evidence(observation.frameId(), zone.rect(),
                                foreground, Map.of("zone", zone.id(), "coverage", coverage)),
                                RuleSupport.scope(zone.id())));
                    }
                } else if (coverage <= config.vacantCoverage()) {
                    state.occupiedSince = -1;
                    if (state.vacantSince < 0) {
                        state.vacantSince = observation.frameId();
                    }
                    if (observation.frameId() - state.vacantSince >= config.occupancyFrames()) {
                        events.add(Event.of(EventType.REGION_VACANT, observation.frameId(),
                                observation.timestampNanos(), List.of(), Severity.INFO, 0.8,
                                id(), RuleSupport.evidence(observation.frameId(), zone.rect(),
                                foreground, Map.of("zone", zone.id(), "coverage", coverage)),
                                RuleSupport.scope(zone.id())));
                    }
                } else {
                    state.occupiedSince = -1;
                    state.vacantSince = -1;
                }
            }
            return events;
        }

        private static final class Occupancy {
            private long occupiedSince = -1;
            private long vacantSince = -1;
        }
    }
}
