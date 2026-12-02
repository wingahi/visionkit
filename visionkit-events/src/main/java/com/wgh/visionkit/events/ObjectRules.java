package com.wgh.visionkit.events;

import com.wgh.visionkit.api.Mask;
import com.wgh.visionkit.api.Point2D;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.api.Track;
import com.wgh.visionkit.api.TrackState;
import com.wgh.visionkit.segmentation.Blob;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/** Rules driven by foreground blobs and object-level appearance. */
public final class ObjectRules {
    private ObjectRules() {
    }

    /** Crowd concentration by track count inside a region. */
    public static final class CrowdRule implements EventRule {
        private final EventConfig config;
        private int streak;

        public CrowdRule(EventConfig config) {
            this.config = config;
        }

        @Override
        public String id() {
            return "crowd";
        }

        @Override
        public EventType type() {
            return EventType.CROWD_GATHERING;
        }

        @Override
        public List<Event> onFrame(FrameObservation observation) {
            Rect region = config.crowdRegion() == null
                    ? new Rect(0, 0, observation.width(), observation.height())
                    : config.crowdRegion().rect();
            List<Integer> inside = new ArrayList<>();
            for (Track track : observation.tracks()) {
                if (track.state() == TrackState.CONFIRMED
                        && RuleSupport.inside(region, track.bbox().center())) {
                    inside.add(track.trackId());
                }
            }
            if (inside.size() < config.crowdMinCount()) {
                streak = 0;
                return List.of();
            }
            streak++;
            if (streak < config.crowdFrames()) {
                return List.of();
            }
            double confidence = Math.min(1.0,
                    inside.size() / (2.0 * Math.max(1, config.crowdMinCount())));
            return List.of(Event.of(EventType.CROWD_GATHERING, observation.frameId(),
                    observation.timestampNanos(), inside, Severity.HIGH, confidence, id(),
                    RuleSupport.evidence(observation.frameId(), region,
                            observation.foreground(), Map.of("count", inside.size(),
                                    "trackIds", inside.toString())),
                    RuleSupport.scope("crowd")));
        }
    }

    /** A static foreground blob with no owning track nearby. */
    public static final class AbandonedObjectRule implements EventRule {
        private final EventConfig config;
        private final List<BlobState> states = new ArrayList<>();
        private int nextId = 1;

        public AbandonedObjectRule(EventConfig config) {
            this.config = config;
        }

        @Override
        public String id() {
            return "abandoned-object";
        }

        @Override
        public EventType type() {
            return EventType.ABANDONED_OBJECT;
        }

        @Override
        public List<Event> onFrame(FrameObservation observation) {
            if (observation.segmentation() == null) {
                return List.of();
            }
            List<Event> events = new ArrayList<>();
            List<BlobState> current = new ArrayList<>();
            for (Blob blob : observation.segmentation().blobs()) {
                if (blob.area() < config.minObjectArea()) {
                    continue;
                }
                BlobState match = null;
                double best = Double.MAX_VALUE;
                for (BlobState state : states) {
                    double distance = RuleSupport.distance(state.centroid, blob.centroid());
                    if (distance <= Math.max(5.0, config.staticMovementPx() * 2)
                            && distance < best) {
                        best = distance;
                        match = state;
                    }
                }
                if (match == null) {
                    match = new BlobState(nextId++, blob.centroid(), blob.bbox(), 1);
                } else {
                    double movement = RuleSupport.distance(match.centroid, blob.centroid());
                    match.staticFrames = movement <= config.staticMovementPx()
                            ? match.staticFrames + 1 : 1;
                    match.centroid = blob.centroid();
                    match.bbox = blob.bbox();
                }
                match.lastFrame = observation.frameId();
                current.add(match);
                if (match.staticFrames >= config.abandonedFrames() && !hasOwner(observation, blob)) {
                    events.add(Event.of(EventType.ABANDONED_OBJECT, observation.frameId(),
                            observation.timestampNanos(), List.of(), Severity.MEDIUM, 0.6,
                            id(), RuleSupport.evidence(observation.frameId(), blob.bbox(),
                            observation.foreground(), Map.of("area", blob.area(),
                                    "staticFrames", match.staticFrames,
                                    "blobId", match.id)),
                            RuleSupport.scope("abandoned-" + match.id)));
                }
            }
            states.clear();
            states.addAll(current);
            return events;
        }

        private boolean hasOwner(FrameObservation observation, Blob blob) {
            for (Track track : observation.tracks()) {
                if (RuleSupport.distance(track.bbox().center(), blob.centroid())
                        <= config.ownerDistance()) {
                    return true;
                }
            }
            return false;
        }

        private static final class BlobState {
            private final int id;
            private Point2D centroid;
            private Rect bbox;
            private int staticFrames;
            private long lastFrame;

            private BlobState(int id, Point2D centroid, Rect bbox, int staticFrames) {
                this.id = id;
                this.centroid = centroid;
                this.bbox = bbox;
                this.staticFrames = staticFrames;
            }
        }
    }

    /** A previously static blob disappears for several frames. */
    public static final class ObjectRemovedRule implements EventRule {
        private final EventConfig config;
        private final List<Watched> watched = new ArrayList<>();
        private int nextId = 1;

        public ObjectRemovedRule(EventConfig config) {
            this.config = config;
        }

        @Override
        public String id() {
            return "object-removed";
        }

        @Override
        public EventType type() {
            return EventType.OBJECT_REMOVED;
        }

        @Override
        public List<Event> onFrame(FrameObservation observation) {
            if (observation.segmentation() == null) {
                return List.of();
            }
            List<Event> events = new ArrayList<>();
            for (Blob blob : observation.segmentation().blobs()) {
                if (blob.area() < config.minObjectArea()) {
                    continue;
                }
                Watched match = nearest(blob);
                if (match == null) {
                    watched.add(new Watched(nextId++, blob.centroid(), blob.bbox(),
                            observation.frameId()));
                } else {
                    match.centroid = blob.centroid();
                    match.bbox = blob.bbox();
                    match.lastSeen = observation.frameId();
                    match.missing = 0;
                    match.stableFrames++;
                }
            }
            Iterator<Watched> iterator = watched.iterator();
            while (iterator.hasNext()) {
                Watched item = iterator.next();
                if (item.lastSeen == observation.frameId()) {
                    continue;
                }
                item.missing++;
                if (item.stableFrames >= config.removalFrames()
                        && item.missing >= config.removalFrames()) {
                    events.add(Event.of(EventType.OBJECT_REMOVED, observation.frameId(),
                            observation.timestampNanos(), List.of(), Severity.LOW, 0.5,
                            id(), RuleSupport.evidence(observation.frameId(), item.bbox,
                            null, Map.of("missingFrames", item.missing,
                                    "stableFrames", item.stableFrames, "blobId", item.id)),
                            RuleSupport.scope("removed-" + item.id)));
                    iterator.remove();
                }
            }
            return events;
        }

        private Watched nearest(Blob blob) {
            Watched best = null;
            double bestDistance = Math.max(5.0, config.staticMovementPx() * 2);
            for (Watched item : watched) {
                double distance = RuleSupport.distance(item.centroid, blob.centroid());
                if (distance <= bestDistance) {
                    bestDistance = distance;
                    best = item;
                }
            }
            return best;
        }

        private static final class Watched {
            private final int id;
            private Point2D centroid;
            private Rect bbox;
            private long lastSeen;
            private int missing;
            private int stableFrames = 1;

            private Watched(int id, Point2D centroid, Rect bbox, long lastSeen) {
                this.id = id;
                this.centroid = centroid;
                this.bbox = bbox;
                this.lastSeen = lastSeen;
            }
        }
    }

    /** A small track accelerates sharply and moves upward/inconsistently: a throw candidate. */
    public static final class ThrownObjectRule implements EventRule {
        private final EventConfig config;
        private final TrackHistory history;
        private final Map<Integer, Long> lastEmitted = new HashMap<>();

        public ThrownObjectRule(EventConfig config) {
            this.config = config;
            this.history = new TrackHistory(20);
        }

        @Override
        public String id() {
            return "thrown-object";
        }

        @Override
        public EventType type() {
            return EventType.OBJECT_THROWN;
        }

        @Override
        public List<Event> onFrame(FrameObservation observation) {
            history.update(observation);
            List<Event> events = new ArrayList<>();
            for (Track track : observation.tracks()) {
                int id = track.trackId();
                if (history.size(id) < 4) {
                    continue;
                }
                double area = track.bbox().area();
                if (area > config.minObjectArea() * 2) {
                    continue;
                }
                double speed = history.speed(id);
                double[] velocity = history.velocity(id);
                Long last = lastEmitted.get(id);
                if (last != null && observation.frameId() - last < 30) {
                    continue;
                }
                if (speed >= config.runningSpeed() * 3 && velocity[1] < -0.5) {
                    events.add(Event.of(EventType.OBJECT_THROWN, observation.frameId(),
                            observation.timestampNanos(), List.of(id), Severity.LOW, 0.4,
                            id(), RuleSupport.evidence(observation.frameId(), track.bbox(),
                            null, Map.of("speed", speed, "vy", velocity[1], "area", area)),
                            RuleSupport.scope("thrown")));
                    lastEmitted.put(id, observation.frameId());
                }
            }
            return events;
        }
    }

    /** RPCA defect score exceeds the configured threshold. */
    public static final class SurfaceDefectRule implements EventRule {
        private final EventConfig config;

        public SurfaceDefectRule(EventConfig config) {
            this.config = config;
        }

        @Override
        public String id() {
            return "surface-defect";
        }

        @Override
        public EventType type() {
            return EventType.SURFACE_DEFECT;
        }

        @Override
        public List<Event> onFrame(FrameObservation observation) {
            Double score = observation.defectScore();
            if (score == null || score < config.defectScoreThreshold()) {
                return List.of();
            }
            Rect region = null;
            Blob largest = null;
            for (Blob blob : observation.defectBlobs()) {
                if (largest == null || blob.area() > largest.area()) {
                    largest = blob;
                }
            }
            if (largest != null) {
                region = largest.bbox();
            } else {
                region = new Rect(0, 0, observation.width(), observation.height());
            }
            Mask mask = observation.defectMask();
            double confidence = Math.min(1.0,
                    score / (2.0 * Math.max(1e-6, config.defectScoreThreshold())));
            return List.of(Event.of(EventType.SURFACE_DEFECT, observation.frameId(),
                    observation.timestampNanos(), List.of(), Severity.MEDIUM, confidence, id(),
                    RuleSupport.evidence(observation.frameId(), region, mask,
                            Map.of("defectScore", score,
                                    "blobs", observation.defectBlobs().size())),
                    RuleSupport.scope("surface-defect")));
        }
    }
}
