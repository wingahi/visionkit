package com.wgh.visionkit.events;

import com.wgh.visionkit.api.Point2D;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.api.Track;
import com.wgh.visionkit.api.TrackEvent;
import com.wgh.visionkit.api.TrackEventType;
import com.wgh.visionkit.api.TrackState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Rules driven by tracker events, track overlap, absence and line crossings. */
public final class TrackRules {
    private TrackRules() {
    }

    /** Lost / re-identified / interrupted track lifecycle. */
    public static final class TrackLifecycleRule implements EventRule {
        private final EventConfig config;
        private final Map<Integer, Lost> lost = new LinkedHashMap<>();
        private long lastFrame = -1;
        private long lastTimestamp;

        public TrackLifecycleRule(EventConfig config) {
            this.config = config;
        }

        @Override
        public String id() {
            return "track-lifecycle";
        }

        @Override
        public EventType type() {
            return EventType.TARGET_LOST;
        }

        @Override
        public List<Event> onFrame(FrameObservation observation) {
            lastFrame = observation.frameId();
            lastTimestamp = observation.timestampNanos();
            List<Event> events = new ArrayList<>();
            for (TrackEvent event : observation.trackEvents()) {
                if (event.type() == TrackEventType.LOST) {
                    Track track = RuleSupport.trackById(observation.tracks(), event.trackId());
                    Rect region = track == null ? null : track.bbox();
                    lost.put(event.trackId(), new Lost(observation.frameId(),
                            observation.timestampNanos(), region));
                    events.add(Event.of(EventType.TARGET_LOST, observation.frameId(),
                            observation.timestampNanos(), List.of(event.trackId()),
                            Severity.LOW, 0.8, id(),
                            RuleSupport.evidence(observation.frameId(), region, null,
                                    Map.of("trackId", event.trackId())),
                            RuleSupport.scope("lost-" + event.trackId())));
                } else if (event.type() == TrackEventType.REIDENTIFIED) {
                    Lost previous = lost.remove(event.trackId());
                    if (previous != null) {
                        events.add(Event.of(EventType.TARGET_REAPPEARED, observation.frameId(),
                                observation.timestampNanos(), List.of(event.trackId()),
                                Severity.LOW, 0.9, id(),
                                RuleSupport.evidence(observation.frameId(), previous.region,
                                        null, Map.of("lostFrames",
                                                observation.frameId() - previous.frame)),
                                RuleSupport.scope("reappeared-" + event.trackId())));
                    }
                }
            }
            return events;
        }

        @Override
        public List<Event> finish() {
            List<Event> events = new ArrayList<>();
            for (Map.Entry<Integer, Lost> entry : lost.entrySet()) {
                Lost item = entry.getValue();
                long duration = Math.max(0, lastFrame - item.frame);
                if (duration >= config.trackInterruptedFrames()) {
                    events.add(new Event(null, EventType.TRACK_INTERRUPTED,
                            item.frame, lastFrame, item.timestamp, lastTimestamp,
                            List.of(entry.getKey()), Severity.MEDIUM, 0.7, List.of(id()),
                            RuleSupport.evidence(item.frame, item.region, null,
                                    Map.of("lostFrames", duration)),
                            Map.of("scope", "interrupted-" + entry.getKey())));
                }
            }
            return events;
        }

        private record Lost(long frame, long timestamp, Rect region) {
        }
    }

    /** Pairwise track box overlap above the occlusion IoU threshold. */
    public static final class OcclusionRule implements EventRule {
        private static final int MAX_TRACKS = 32;
        private final EventConfig config;

        public OcclusionRule(EventConfig config) {
            this.config = config;
        }

        @Override
        public String id() {
            return "occlusion";
        }

        @Override
        public EventType type() {
            return EventType.OCCLUSION;
        }

        @Override
        public List<Event> onFrame(FrameObservation observation) {
            List<Track> tracks = new ArrayList<>();
            for (Track track : observation.tracks()) {
                if (track.state() == TrackState.CONFIRMED) {
                    tracks.add(track);
                }
                if (tracks.size() >= MAX_TRACKS) {
                    break;
                }
            }
            List<Event> events = new ArrayList<>();
            for (int i = 0; i < tracks.size(); i++) {
                for (int j = i + 1; j < tracks.size(); j++) {
                    float iou = tracks.get(i).bbox().iou(tracks.get(j).bbox());
                    if (iou < config.occlusionIoU()) {
                        continue;
                    }
                    List<Integer> ids = List.of(tracks.get(i).trackId(),
                            tracks.get(j).trackId());
                    Rect region = tracks.get(i).bbox().intersection(tracks.get(j).bbox());
                    events.add(Event.of(EventType.OCCLUSION, observation.frameId(),
                            observation.timestampNanos(), ids, Severity.LOW,
                            Math.min(1.0, iou / 0.5), id(),
                            RuleSupport.evidence(observation.frameId(), region, null,
                                    Map.of("iou", iou)),
                            RuleSupport.scope("occlusion")));
                }
            }
            return events;
        }
    }

    /** Long stretch with no tracks and almost no foreground. */
    public static final class NoDetectionRule implements EventRule {
        private final EventConfig config;
        private int streak;

        public NoDetectionRule(EventConfig config) {
            this.config = config;
        }

        @Override
        public String id() {
            return "no-detection";
        }

        @Override
        public EventType type() {
            return EventType.NO_DETECTION;
        }

        @Override
        public List<Event> onFrame(FrameObservation observation) {
            boolean quiet = observation.tracks().isEmpty()
                    && (observation.segmentation() == null
                    || observation.sceneChangeScore() <= config.noDetectionCoverage());
            if (!quiet) {
                streak = 0;
                return List.of();
            }
            streak++;
            if (streak < config.noDetectionFrames()) {
                return List.of();
            }
            return List.of(Event.of(EventType.NO_DETECTION, observation.frameId(),
                    observation.timestampNanos(), List.of(), Severity.INFO, 0.9, id(),
                    RuleSupport.evidence(observation.frameId(),
                            new Rect(0, 0, observation.width(), observation.height()),
                            null, Map.of("frames", streak)),
                    RuleSupport.scope("no-detection")));
        }
    }

    /** Line-crossing entry/exit counts plus a final peak-concurrency summary. */
    public static final class CountingRule implements EventRule {
        private final EventConfig config;
        private final Map<String, Double> sides = new HashMap<>();
        private final Map<String, Integer> entries = new LinkedHashMap<>();
        private final Map<String, Integer> exits = new LinkedHashMap<>();
        private int peakCount;
        private long peakFrame;
        private long peakTimestamp;
        private int width;
        private int height;

        public CountingRule(EventConfig config) {
            this.config = config;
            for (CrossLine line : config.lines()) {
                entries.put(line.id(), 0);
                exits.put(line.id(), 0);
            }
        }

        @Override
        public String id() {
            return "counting";
        }

        @Override
        public EventType type() {
            return EventType.ENTRY;
        }

        @Override
        public List<Event> onFrame(FrameObservation observation) {
            width = observation.width();
            height = observation.height();
            List<Event> events = new ArrayList<>();
            int concurrent = 0;
            for (Track track : observation.tracks()) {
                if (track.state() == TrackState.CONFIRMED) {
                    concurrent++;
                }
                Point2D center = track.bbox().center();
                for (CrossLine line : config.lines()) {
                    String key = line.id() + "#" + track.trackId();
                    double side = line.side(center);
                    Double previous = sides.put(key, side);
                    if (previous == null || Math.abs(previous) < 1e-3
                            || Math.abs(side) < 1e-3 || Math.signum(previous) == Math.signum(side)) {
                        continue;
                    }
                    boolean positive = side > 0;
                    boolean entry = positive == line.entryIntoPositiveSide();
                    EventType type = entry ? EventType.ENTRY : EventType.EXIT;
                    Map<String, Integer> counter = entry ? entries : exits;
                    counter.merge(line.id(), 1, Integer::sum);
                    events.add(Event.of(type, observation.frameId(),
                            observation.timestampNanos(), List.of(track.trackId()),
                            Severity.INFO, 0.85, id(),
                            RuleSupport.evidence(observation.frameId(),
                                    new Rect(center.x() - 2, center.y() - 2,
                                            center.x() + 2, center.y() + 2), null,
                                    Map.of("line", line.id(), "direction",
                                            positive ? "positive" : "negative")),
                            RuleSupport.scope(line.id())));
                }
            }
            if (concurrent > peakCount) {
                peakCount = concurrent;
                peakFrame = observation.frameId();
                peakTimestamp = observation.timestampNanos();
            }
            return events;
        }

        @Override
        public List<Event> finish() {
            if (peakCount == 0) {
                return List.of();
            }
            StringBuilder lines = new StringBuilder();
            for (CrossLine line : config.lines()) {
                if (lines.length() > 0) {
                    lines.append(';');
                }
                lines.append(line.id()).append(":entry=").append(entries.get(line.id()))
                        .append(",exit=").append(exits.get(line.id()));
            }
            Map<String, String> notes = new LinkedHashMap<>();
            notes.put("scope", "peak-count");
            notes.put("peakCount", Integer.toString(peakCount));
            notes.put("peakFrame", Long.toString(peakFrame));
            notes.put("crossings", lines.toString());
            return List.of(new Event(null, EventType.PEAK_COUNT, peakFrame, peakFrame,
                    peakTimestamp, peakTimestamp, List.of(), Severity.INFO, 1.0, List.of(id()),
                    RuleSupport.evidence(peakFrame, new Rect(0, 0, width, height), null,
                            Map.of("peakCount", peakCount, "crossings", lines.toString())),
                    notes));
        }
    }
}
