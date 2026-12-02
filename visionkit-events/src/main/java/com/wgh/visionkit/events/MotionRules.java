package com.wgh.visionkit.events;

import com.wgh.visionkit.api.Point2D;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.api.Track;
import com.wgh.visionkit.api.TrackState;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Rules driven by track motion: wrong way, direction change, running, stop, fall, following. */
public final class MotionRules {
    private MotionRules() {
    }

    /** Track motion opposes the configured allowed direction. */
    public static final class WrongWayRule implements EventRule {
        private final EventConfig config;
        private final TrackHistory history;

        public WrongWayRule(EventConfig config) {
            this.config = config;
            this.history = new TrackHistory(60);
        }

        @Override
        public String id() {
            return "wrong-way";
        }

        @Override
        public EventType type() {
            return EventType.WRONG_WAY;
        }

        @Override
        public List<Event> onFrame(FrameObservation observation) {
            history.update(observation);
            List<Event> events = new ArrayList<>();
            for (Track track : observation.tracks()) {
                double speed = history.speed(track.trackId());
                if (speed < config.minDirectionSpeed() || history.size(track.trackId()) < 3) {
                    continue;
                }
                double angle = history.meanAngle(track.trackId(), config.directionWindow());
                double difference = RuleSupport.angleDifference(angle,
                        config.allowedDirectionDegrees());
                if (difference > config.wrongWayAngleDegrees()) {
                    double confidence = Math.min(1.0, difference / 180.0 + 0.25);
                    events.add(Event.of(EventType.WRONG_WAY, observation.frameId(),
                            observation.timestampNanos(), List.of(track.trackId()),
                            Severity.MEDIUM, confidence, id(),
                            RuleSupport.evidence(observation.frameId(), track.bbox(),
                                    null, Map.of("angle", angle,
                                            "allowed", config.allowedDirectionDegrees(),
                                            "difference", difference, "speed", speed)),
                            RuleSupport.scope("wrong-way")));
                }
            }
            return events;
        }
    }

    /** Abrupt change of the velocity angle within a short window. */
    public static final class DirectionChangeRule implements EventRule {
        private final EventConfig config;
        private final TrackHistory history;

        public DirectionChangeRule(EventConfig config) {
            this.config = config;
            this.history = new TrackHistory(60);
        }

        @Override
        public String id() {
            return "direction-change";
        }

        @Override
        public EventType type() {
            return EventType.DIRECTION_CHANGE;
        }

        @Override
        public List<Event> onFrame(FrameObservation observation) {
            history.update(observation);
            List<Event> events = new ArrayList<>();
            for (Track track : observation.tracks()) {
                int id = track.trackId();
                if (history.size(id) < config.directionChangeFrames() + 1) {
                    continue;
                }
                double speed = history.speed(id);
                if (speed < config.minDirectionSpeed()) {
                    continue;
                }
                double mean = history.meanAngle(id, config.directionChangeFrames());
                double current = history.velocityAngle(id);
                double difference = RuleSupport.angleDifference(mean, current);
                if (difference > config.directionChangeDegrees()) {
                    double confidence = Math.min(1.0, difference / 180.0 + 0.2);
                    events.add(Event.of(EventType.DIRECTION_CHANGE, observation.frameId(),
                            observation.timestampNanos(), List.of(id), Severity.LOW,
                            confidence, id(), RuleSupport.evidence(observation.frameId(),
                            track.bbox(), null, Map.of("previousAngle", mean,
                                    "currentAngle", current, "difference", difference)),
                            RuleSupport.scope("direction-change")));
                }
            }
            return events;
        }
    }

    /** Sustained speed above the running threshold. */
    public static final class RunningRule implements EventRule {
        private final EventConfig config;
        private final TrackHistory history;
        private final Map<Integer, Integer> above = new HashMap<>();

        public RunningRule(EventConfig config) {
            this.config = config;
            this.history = new TrackHistory(30);
        }

        @Override
        public String id() {
            return "running";
        }

        @Override
        public EventType type() {
            return EventType.RUNNING;
        }

        @Override
        public List<Event> onFrame(FrameObservation observation) {
            history.update(observation);
            List<Event> events = new ArrayList<>();
            for (Track track : observation.tracks()) {
                int id = track.trackId();
                double speed = history.speed(id);
                if (speed >= config.runningSpeed()) {
                    int count = above.merge(id, 1, Integer::sum);
                    if (count >= config.runningFrames()) {
                        double confidence = Math.min(1.0,
                                speed / (2.0 * config.runningSpeed()));
                        events.add(Event.of(EventType.RUNNING, observation.frameId(),
                                observation.timestampNanos(), List.of(id), Severity.MEDIUM,
                                confidence, id(), RuleSupport.evidence(observation.frameId(),
                                track.bbox(), null,
                                Map.of("speed", speed, "frames", count)),
                                RuleSupport.scope("running")));
                    }
                } else {
                    above.put(id, 0);
                }
            }
            return events;
        }
    }

    /** A fast track that drops to near-zero speed within a few frames. */
    public static final class SuddenStopRule implements EventRule {
        private final EventConfig config;
        private final TrackHistory history;
        private final Map<Integer, Integer> stoppedFrames = new HashMap<>();
        private final Map<Integer, Double> lastHighSpeed = new HashMap<>();

        public SuddenStopRule(EventConfig config) {
            this.config = config;
            this.history = new TrackHistory(30);
        }

        @Override
        public String id() {
            return "sudden-stop";
        }

        @Override
        public EventType type() {
            return EventType.SUDDEN_STOP;
        }

        @Override
        public List<Event> onFrame(FrameObservation observation) {
            history.update(observation);
            List<Event> events = new ArrayList<>();
            for (Track track : observation.tracks()) {
                int id = track.trackId();
                double speed = history.speed(id);
                if (speed >= config.priorRunningSpeed()) {
                    lastHighSpeed.put(id, speed);
                    stoppedFrames.put(id, 0);
                    continue;
                }
                if (speed > config.stopSpeed()) {
                    stoppedFrames.put(id, 0);
                    continue;
                }
                int count = stoppedFrames.merge(id, 1, Integer::sum);
                double high = lastHighSpeed.getOrDefault(id, 0.0);
                if (count >= config.stopFrames() && high >= config.priorRunningSpeed()) {
                    events.add(Event.of(EventType.SUDDEN_STOP, observation.frameId(),
                            observation.timestampNanos(), List.of(id), Severity.MEDIUM,
                            0.6, id(), RuleSupport.evidence(observation.frameId(),
                            track.bbox(), null, Map.of("priorSpeed", high,
                                    "currentSpeed", speed)),
                            RuleSupport.scope("sudden-stop")));
                    lastHighSpeed.put(id, 0.0);
                }
            }
            return events;
        }
    }

    /** Speed exceeds the track's own recent mean by the configured z-score. */
    public static final class SpeedAnomalyRule implements EventRule {
        private final EventConfig config;
        private final TrackHistory history;
        private final Map<Integer, Deque<Double>> speeds = new HashMap<>();

        public SpeedAnomalyRule(EventConfig config) {
            this.config = config;
            this.history = new TrackHistory(60);
        }

        @Override
        public String id() {
            return "speed-anomaly";
        }

        @Override
        public EventType type() {
            return EventType.SPEED_ANOMALY;
        }

        @Override
        public List<Event> onFrame(FrameObservation observation) {
            history.update(observation);
            List<Event> events = new ArrayList<>();
            for (Track track : observation.tracks()) {
                int id = track.trackId();
                double speed = history.speed(id);
                Deque<Double> deque = speeds.computeIfAbsent(id, ignored -> new ArrayDeque<>());
                if (deque.size() >= 8) {
                    double[] values = new double[deque.size()];
                    int index = 0;
                    for (double value : deque) {
                        values[index++] = value;
                    }
                    double mean = RuleSupport.mean(values);
                    double std = Math.max(0.05, RuleSupport.std(values, mean));
                    double z = (speed - mean) / std;
                    if (z >= config.speedZScore() && speed >= config.minDirectionSpeed()) {
                        double confidence = Math.min(1.0, z / (2.0 * config.speedZScore()));
                        events.add(Event.of(EventType.SPEED_ANOMALY, observation.frameId(),
                                observation.timestampNanos(), List.of(id), Severity.LOW,
                                confidence, id(), RuleSupport.evidence(observation.frameId(),
                                track.bbox(), null, Map.of("speed", speed, "mean", mean,
                                        "zScore", z)),
                                RuleSupport.scope("speed-anomaly")));
                    }
                }
                deque.addLast(speed);
                while (deque.size() > config.speedHistory()) {
                    deque.removeFirst();
                }
            }
            return events;
        }
    }

    /** Appearance-only fall candidate: upright aspect flips to wide and stays wide. */
    public static final class FallCandidateRule implements EventRule {
        private final EventConfig config;
        private final Map<Integer, State> states = new HashMap<>();

        public FallCandidateRule(EventConfig config) {
            this.config = config;
        }

        @Override
        public String id() {
            return "fall-candidate";
        }

        @Override
        public EventType type() {
            return EventType.FALL_CANDIDATE;
        }

        @Override
        public List<Event> onFrame(FrameObservation observation) {
            List<Event> events = new ArrayList<>();
            for (Track track : observation.tracks()) {
                Rect box = track.bbox();
                if (box.height() <= 0f) {
                    continue;
                }
                double aspect = box.width() / box.height();
                State state = states.computeIfAbsent(track.trackId(), ignored -> new State());
                if (aspect >= config.fallAspectRatio()) {
                    state.wideFrames++;
                } else {
                    state.wideFrames = 0;
                }
                if (aspect <= config.uprightAspectRatio()) {
                    state.wasUpright = true;
                }
                if (state.wasUpright && state.wideFrames >= config.fallFrames()) {
                    events.add(Event.of(EventType.FALL_CANDIDATE, observation.frameId(),
                            observation.timestampNanos(), List.of(track.trackId()),
                            Severity.MEDIUM, 0.55, id(),
                            RuleSupport.evidence(observation.frameId(), box, null,
                                    Map.of("aspect", aspect, "wideFrames", state.wideFrames,
                                            "note", "appearance-only candidate")),
                            RuleSupport.scope("fall-candidate")));
                    state.wasUpright = false;
                }
            }
            return events;
        }

        private static final class State {
            private boolean wasUpright;
            private int wideFrames;
        }
    }

    /** Two tracks keep a short distance and correlated velocity for several frames. */
    public static final class FollowingRule implements EventRule {
        private static final int MAX_TRACKS = 28;
        private final EventConfig config;
        private final TrackHistory history;
        private final Map<String, Integer> streaks = new HashMap<>();

        public FollowingRule(EventConfig config) {
            this.config = config;
            this.history = new TrackHistory(30);
        }

        @Override
        public String id() {
            return "following";
        }

        @Override
        public EventType type() {
            return EventType.FOLLOWING;
        }

        @Override
        public List<Event> onFrame(FrameObservation observation) {
            history.update(observation);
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
                    Track first = tracks.get(i);
                    Track second = tracks.get(j);
                    double distance = RuleSupport.distance(first.bbox().center(),
                            second.bbox().center());
                    if (distance > config.followDistance()) {
                        continue;
                    }
                    double[] v1 = history.velocity(first.trackId());
                    double[] v2 = history.velocity(second.trackId());
                    double n1 = Math.hypot(v1[0], v1[1]);
                    double n2 = Math.hypot(v2[0], v2[1]);
                    if (n1 < config.minDirectionSpeed() || n2 < config.minDirectionSpeed()) {
                        continue;
                    }
                    double cosine = (v1[0] * v2[0] + v1[1] * v2[1]) / (n1 * n2);
                    String key = Math.min(first.trackId(), second.trackId()) + "#"
                            + Math.max(first.trackId(), second.trackId());
                    if (cosine >= config.followCosine()) {
                        int streak = streaks.merge(key, 1, Integer::sum);
                        if (streak >= config.followFrames()) {
                            List<Integer> ids = List.of(first.trackId(), second.trackId());
                            events.add(Event.of(EventType.FOLLOWING, observation.frameId(),
                                    observation.timestampNanos(), ids, Severity.MEDIUM,
                                    Math.min(1.0, 0.5 + 0.5 * cosine), id(),
                                    RuleSupport.evidence(observation.frameId(),
                                            RuleSupport.union(observation.tracks(), ids),
                                            null, Map.of("distance", distance,
                                                    "cosine", cosine, "frames", streak)),
                                    RuleSupport.scope("following")));
                        }
                    } else {
                        streaks.put(key, 0);
                    }
                }
            }
            return events;
        }
    }
}
