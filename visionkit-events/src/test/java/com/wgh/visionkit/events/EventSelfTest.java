package com.wgh.visionkit.events;

import com.wgh.visionkit.api.BackendInfo;
import com.wgh.visionkit.api.Mask;
import com.wgh.visionkit.api.Point2D;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.api.Track;
import com.wgh.visionkit.api.TrackEvent;
import com.wgh.visionkit.api.TrackEventType;
import com.wgh.visionkit.api.TrackState;
import com.wgh.visionkit.flow.FlowEstimation;
import com.wgh.visionkit.flow.FlowField;
import com.wgh.visionkit.flow.FlowStatus;
import com.wgh.visionkit.segmentation.Blob;
import com.wgh.visionkit.segmentation.SegmentationResult;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Plain-JDK self checks for {@code visionkit-events}. Run with:
 * {@code java -cp target/classes:target/test-classes:<deps> com.wgh.visionkit.events.EventSelfTest}.
 */
public final class EventSelfTest {
    private static int checks;

    public static void main(String[] args) {
        zoneRules();
        motionRules();
        objectRules();
        cameraRules();
        trackRules();
        mergeAndCustomRules();
        catalog();
        System.out.println("ALL EVENT SELF-CHECKS PASSED (" + checks + " assertions)");
    }

    private static void zoneRules() {
        EventConfig config = EventConfig.builder()
                .zones(List.of(new Zone("gate", new Rect(50, 0, 100, 100))))
                .occupancyRegions(List.of(new Zone("car", new Rect(0, 0, 50, 50))))
                .dwell(5, 10)
                .occupancy(0.2, 0.05, 2)
                .merging(2, 0)
                .build();
        EventEngine engine = new EventEngine(config);
        List<FrameObservation> frames = new ArrayList<>();
        Blob blob = new Blob(new Rect(10, 10, 40, 40), 900, new Point2D(25, 25));
        for (int f = 0; f < 16; f++) {
            List<Track> tracks = new ArrayList<>();
            tracks.add(track(1, 10 + f * 8, 50, 30 + f * 8, 80));
            tracks.add(track(2, 200, 200, 210, 240));
            SegmentationResult segmentation = f <= 10
                    ? segmentation(blob, 320, 240) : segmentation(null, 320, 240);
            frames.add(FrameObservation.builder(f, f * 40_000_000L, 320, 240)
                    .tracks(tracks).segmentation(segmentation).build());
        }
        List<Event> events = run(engine, frames);
        assertEvent(events, EventType.INTRUSION);
        assertEvent(events, EventType.LOITERING);
        assertEvent(events, EventType.REGION_OCCUPIED);
        assertEvent(events, EventType.REGION_VACANT);
    }

    private static void motionRules() {
        EventConfig config = EventConfig.builder()
                .direction(0, 120, 0.5, 3)
                .directionChange(60, 3)
                .running(5, 3, 0.5, 4, 2)
                .fall(1.5, 0.8, 2)
                .following(60, 0.9, 3)
                .occlusion(0.3)
                .speedAnomaly(2.0, 20)
                .merging(2, 0)
                .build();
        EventEngine engine = new EventEngine(config);
        List<FrameObservation> frames = new ArrayList<>();
        for (int f = 0; f < 16; f++) {
            List<Track> tracks = new ArrayList<>();
            // running right
            tracks.add(track(1, 10 + f * 10, 40, 30 + f * 10, 60));
            // wrong way: moves left
            tracks.add(track(2, 300 - f * 10, 40, 320, 60));
            // direction change at frame 8
            int x3 = f < 8 ? 100 + f * 8 : 164 - (f - 8) * 8;
            tracks.add(track(3, x3, 120, x3 + 20, 160));
            // sudden stop after frame 6
            tracks.add(track(4, f < 6 ? 20 + f * 10 : 80, 180, 100, 220));
            // fall: tall then wide
            if (f < 3) {
                tracks.add(track(5, 240, 20, 260, 80));
            } else {
                tracks.add(track(5, 220, 60, 280, 80));
            }
            // following pair
            tracks.add(track(6, 50 + f * 4, 200, 70 + f * 4, 230));
            tracks.add(track(7, 70 + f * 4, 200, 90 + f * 4, 230));
            // occlusion pair
            tracks.add(track(8, 150, 100, 200, 160));
            tracks.add(track(9, 160, 105, 210, 165));
            // speed anomaly: slow then fast
            int x10 = f < 8 ? 10 + f : 18 + (f - 8) * 30;
            tracks.add(track(10, x10, 10, x10 + 20, 30));
            frames.add(FrameObservation.builder(f, f * 40_000_000L, 320, 240)
                    .tracks(tracks).build());
        }
        List<Event> events = run(engine, frames);
        assertEvent(events, EventType.RUNNING);
        assertEvent(events, EventType.WRONG_WAY);
        assertEvent(events, EventType.DIRECTION_CHANGE);
        assertEvent(events, EventType.SUDDEN_STOP);
        assertEvent(events, EventType.FALL_CANDIDATE);
        assertEvent(events, EventType.FOLLOWING);
        assertEvent(events, EventType.OCCLUSION);
        assertEvent(events, EventType.SPEED_ANOMALY);
    }

    private static void objectRules() {
        EventConfig config = EventConfig.builder()
                .objects(100, 3, 3, 3, 30)
                .crowd(3, 2, null)
                .defect(0.01)
                .merging(2, 0)
                .build();
        EventEngine engine = new EventEngine(config);
        Blob blob = new Blob(new Rect(10, 10, 40, 40), 900, new Point2D(25, 25));
        List<FrameObservation> frames = new ArrayList<>();
        for (int f = 0; f < 16; f++) {
            List<Track> tracks = new ArrayList<>();
            tracks.add(track(1, 200, 200, 220, 230));
            tracks.add(track(2, 240, 200, 260, 230));
            tracks.add(track(3, 280, 200, 300, 230));
            SegmentationResult segmentation = f <= 10
                    ? segmentation(blob, 320, 240) : segmentation(null, 320, 240);
            frames.add(FrameObservation.builder(f, f * 40_000_000L, 320, 240)
                    .tracks(tracks).segmentation(segmentation).build());
        }
        List<Event> events = run(engine, frames);
        assertEvent(events, EventType.ABANDONED_OBJECT);
        assertEvent(events, EventType.OBJECT_REMOVED);
        assertEvent(events, EventType.CROWD_GATHERING);

        EventEngine defectEngine = new EventEngine(EventConfig.builder()
                .defect(0.01).disableRules("crowd", "abandoned-object", "object-removed",
                        "track-lifecycle", "occlusion", "no-detection", "counting").build());
        Mask defectMask = new Mask(320, 240);
        defectMask.set(30, 30, true);
        FrameObservation defect = FrameObservation.builder(0, 0, 320, 240)
                .defect(0.02, List.of(blob), defectMask).build();
        List<Event> defectEvents = run(defectEngine, List.of(defect));
        assertEvent(defectEvents, EventType.SURFACE_DEFECT);
    }

    private static void cameraRules() {
        EventConfig config = EventConfig.builder()
                .camera(2.0, 0.5, 0.8, 2, 0.2)
                .merging(0, 0)
                .build();
        EventEngine shiftEngine = new EventEngine(config);
        List<FrameObservation> shiftFrames = new ArrayList<>();
        for (int f = 0; f < 5; f++) {
            shiftFrames.add(FrameObservation.builder(f, f * 40_000_000L, 320, 240)
                    .flow(flow(320, 240, 5, 0, false)).build());
        }
        assertEvent(run(shiftEngine, shiftFrames), EventType.CAMERA_SHIFT);

        EventEngine shakeEngine = new EventEngine(config);
        List<FrameObservation> shakeFrames = new ArrayList<>();
        for (int f = 0; f < 5; f++) {
            shakeFrames.add(FrameObservation.builder(f, f * 40_000_000L, 320, 240)
                    .flow(flow(320, 240, 5, 0, true)).build());
        }
        assertEvent(run(shakeEngine, shakeFrames), EventType.CAMERA_SHAKE);

        EventEngine sceneEngine = new EventEngine(config);
        List<FrameObservation> sceneFrames = new ArrayList<>();
        for (int f = 0; f < 6; f++) {
            float score = f < 3 ? 0.9f : 0.1f;
            sceneFrames.add(FrameObservation.builder(f, f * 40_000_000L, 320, 240)
                    .segmentation(segmentation(null, 320, 240, score)).build());
        }
        List<Event> sceneEvents = run(sceneEngine, sceneFrames);
        assertEvent(sceneEvents, EventType.CAMERA_OBSCURED);
        assertEvent(sceneEvents, EventType.SCENE_CHANGE);
    }

    private static void trackRules() {
        EventConfig config = EventConfig.builder()
                .trackLifecycle(10)
                .noDetection(3, 0.01)
                .lines(List.of(new CrossLine("door", new Point2D(0, 79),
                        new Point2D(100, 79), true)))
                .merging(2, 0)
                .build();
        EventEngine engine = new EventEngine(config);
        List<FrameObservation> frames = new ArrayList<>();
        for (int f = 0; f < 18; f++) {
            List<Track> tracks = new ArrayList<>();
            List<TrackEvent> events = new ArrayList<>();
            if (f <= 8) {
                tracks.add(track(12, 10, 50 + f * 2, 30, 90 + f * 2));
            }
            if (f == 1) {
                events.add(new TrackEvent(TrackEventType.LOST, 12, f, f * 40_000_000L));
            }
            if (f == 2) {
                events.add(new TrackEvent(TrackEventType.REIDENTIFIED, 12, f,
                        f * 40_000_000L));
            }
            if (f == 3) {
                events.add(new TrackEvent(TrackEventType.LOST, 12, f, f * 40_000_000L));
            }
            List<Track> finalTracks = new ArrayList<>(tracks);
            if (f <= 8) {
                finalTracks.add(track(13, 150, 50, 180, 90));
                finalTracks.add(track(14, 200, 50, 230, 90));
            }
            frames.add(FrameObservation.builder(f, f * 40_000_000L, 320, 240)
                    .tracks(finalTracks).trackEvents(events).build());
        }
        // empty stretch for NO_DETECTION
        for (int f = 18; f < 26; f++) {
            frames.add(FrameObservation.builder(f, f * 40_000_000L, 320, 240).build());
        }
        List<Event> events = run(engine, frames);
        assertEvent(events, EventType.TARGET_LOST);
        assertEvent(events, EventType.TARGET_REAPPEARED);
        assertEvent(events, EventType.TRACK_INTERRUPTED);
        assertEvent(events, EventType.ENTRY);
        assertEvent(events, EventType.NO_DETECTION);
        Event peak = first(events, EventType.PEAK_COUNT);
        check(peak != null && peak.notes().containsKey("crossings"),
                "peak count event carries crossing totals");
    }

    private static void mergeAndCustomRules() {
        EventConfig config = EventConfig.builder().merging(2, 0).build();
        EventEngine engine = new EventEngine(config);
        engine.register(new EventRule() {
            @Override
            public String id() {
                return "custom";
            }

            @Override
            public EventType type() {
                return EventType.INTRUSION;
            }

            @Override
            public List<Event> onFrame(FrameObservation observation) {
                return List.of(Event.of(EventType.INTRUSION, observation.frameId(),
                        observation.timestampNanos(), List.of(99), Severity.LOW, 0.5, id(),
                        new Evidence(observation.frameId(), new Rect(0, 0, 10, 10), null,
                                Map.of("custom", true)), Map.of("scope", "custom")));
            }
        });
        List<FrameObservation> frames = new ArrayList<>();
        for (int f = 0; f < 5; f++) {
            frames.add(FrameObservation.builder(f, f * 40_000_000L, 320, 240).build());
        }
        List<Event> events = run(engine, frames);
        long customCount = events.stream()
                .filter(e -> e.ruleIds().contains("custom")).count();
        check(customCount == 1, "custom per-frame hits merge into one span, got " + customCount);
        Event merged = events.stream().filter(e -> e.ruleIds().contains("custom"))
                .findFirst().orElseThrow();
        check(merged.startFrame() == 0 && merged.endFrame() == 4,
                "merged span covers frames 0..4: " + merged.startFrame() + ".."
                        + merged.endFrame());

        EventEngine cooldown = new EventEngine(EventConfig.builder().merging(1, 10).build());
        cooldown.register(new EventRule() {
            @Override
            public String id() {
                return "burst";
            }

            @Override
            public EventType type() {
                return EventType.INTRUSION;
            }

            @Override
            public List<Event> onFrame(FrameObservation observation) {
                if (observation.frameId() != 0 && observation.frameId() != 5) {
                    return List.of();
                }
                return List.of(Event.of(EventType.INTRUSION, observation.frameId(),
                        observation.timestampNanos(), List.of(7), Severity.LOW, 0.5, id(),
                        new Evidence(observation.frameId(), new Rect(0, 0, 10, 10), null,
                                Map.of()), Map.of("scope", "burst")));
            }
        });
        List<FrameObservation> burst = new ArrayList<>();
        for (int f = 0; f < 8; f++) {
            burst.add(FrameObservation.builder(f, f * 40_000_000L, 320, 240).build());
        }
        List<Event> burstEvents = run(cooldown, burst);
        long burstCount = burstEvents.stream().filter(e -> e.ruleIds().contains("burst")).count();
        check(burstCount == 1, "duplicate within cooldown is suppressed, got " + burstCount);
    }

    private static void catalog() {
        for (EventType type : EventType.values()) {
            check(type.criteria() != null && !type.criteria().isBlank(),
                    type + " has criteria");
            check(type.requiredInputs() != null && !type.requiredInputs().isBlank(),
                    type + " lists required inputs");
            check(type.unreliableWhen() != null && !type.unreliableWhen().isBlank(),
                    type + " documents unreliable conditions");
        }
        String description = EventCatalog.describe();
        check(description.contains("INTRUSION") && description.contains("SURFACE_DEFECT"),
                "catalog covers all event types");
        check(EventCatalog.builtinRules().size() >= 20, "builtin rule catalogue is populated");
    }

    // ----------------------------------------------------------------- helpers

    private static List<Event> run(EventEngine engine, List<FrameObservation> frames) {
        List<Event> events = new ArrayList<>();
        for (FrameObservation frame : frames) {
            events.addAll(engine.accept(frame));
        }
        events.addAll(engine.finish());
        return events;
    }

    private static Event first(List<Event> events, EventType type) {
        for (Event event : events) {
            if (event.type() == type) {
                return event;
            }
        }
        return null;
    }

    private static void assertEvent(List<Event> events, EventType type) {
        check(first(events, type) != null, "expected event " + type + " in " + types(events));
    }

    private static String types(List<Event> events) {
        List<String> names = new ArrayList<>();
        for (Event event : events) {
            names.add(event.type().name());
        }
        return names.toString();
    }

    private static Track track(int id, float x1, float y1, float x2, float y2) {
        return new Track(id, new Rect(x1, y1, x2, y2), 0.9f, -1, TrackState.CONFIRMED,
                0, 3, 0L);
    }

    private static SegmentationResult segmentation(Blob blob, int width, int height) {
        return segmentation(blob, width, height, 0.05f);
    }

    private static SegmentationResult segmentation(Blob blob, int width, int height, float score) {
        Mask mask = new Mask(width, height);
        List<Blob> blobs = new ArrayList<>();
        if (blob != null) {
            blobs.add(blob);
            int x1 = Math.round(blob.bbox().x1());
            int y1 = Math.round(blob.bbox().y1());
            int x2 = Math.round(blob.bbox().x2());
            int y2 = Math.round(blob.bbox().y2());
            for (int y = y1; y < y2; y++) {
                for (int x = x1; x < x2; x++) {
                    mask.set(x, y, true);
                }
            }
        }
        return new SegmentationResult(mask, blobs, score, BackendInfo.pureJava());
    }

    private static FlowEstimation flow(int width, int height, double dx, double dy,
                                      boolean shaky) {
        float[] fx = new float[width * height];
        float[] fy = new float[width * height];
        List<Point2D> points = new ArrayList<>();
        int index = 0;
        for (int y = 40; y < height; y += 60) {
            for (int x = 40; x < width; x += 60) {
                points.add(new Point2D(x, y));
                if (shaky) {
                    double angle = index * Math.PI / 2;
                    fx[y * width + x] = (float) (5 * Math.cos(angle));
                    fy[y * width + x] = (float) (5 * Math.sin(angle));
                } else {
                    fx[y * width + x] = (float) dx;
                    fy[y * width + x] = (float) dy;
                }
                index++;
            }
        }
        List<FlowStatus> statuses = new ArrayList<>(Collections.nCopies(points.size(),
                FlowStatus.OK));
        return new FlowEstimation(new FlowField(width, height, fx, fy), points, statuses);
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
