package com.wgh.visionkit.events;

import com.wgh.visionkit.api.Point2D;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.flow.FlowEstimation;
import com.wgh.visionkit.flow.FlowStatus;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Rules driven by foreground coverage and global optical flow. */
public final class CameraRules {
    private CameraRules() {
    }

    /** Sustained global translation above the shift threshold. */
    public static final class CameraShiftRule implements EventRule {
        private final EventConfig config;
        private int streak;

        public CameraShiftRule(EventConfig config) {
            this.config = config;
        }

        @Override
        public String id() {
            return "camera-shift";
        }

        @Override
        public EventType type() {
            return EventType.CAMERA_SHIFT;
        }

        @Override
        public List<Event> onFrame(FrameObservation observation) {
            FlowStats stats = FlowStats.of(observation.flow());
            if (stats == null || stats.shiftMagnitude < config.cameraShiftPx()
                    || stats.inlierRatio < 0.85) {
                streak = 0;
                return List.of();
            }
            streak++;
            if (streak < config.cameraFrames()) {
                return List.of();
            }
            double confidence = Math.min(1.0,
                    stats.shiftMagnitude / (2.0 * config.cameraShiftPx())) * stats.inlierRatio;
            return List.of(Event.of(EventType.CAMERA_SHIFT, observation.frameId(),
                    observation.timestampNanos(), List.of(), Severity.MEDIUM, confidence, id(),
                    RuleSupport.evidence(observation.frameId(),
                            new Rect(0, 0, observation.width(), observation.height()), null,
                            Map.of("medianDx", stats.medianDx, "medianDy", stats.medianDy,
                                    "shiftMagnitude", stats.shiftMagnitude,
                                    "inlierRatio", stats.inlierRatio,
                                    "meanMagnitude", stats.magnitude, "points", stats.count)),
                    RuleSupport.scope("camera-shift")));
        }
    }

    /** High global flow direction variance with non-trivial motion. */
    public static final class CameraShakeRule implements EventRule {
        private final EventConfig config;
        private int streak;

        public CameraShakeRule(EventConfig config) {
            this.config = config;
        }

        @Override
        public String id() {
            return "camera-shake";
        }

        @Override
        public EventType type() {
            return EventType.CAMERA_SHAKE;
        }

        @Override
        public List<Event> onFrame(FrameObservation observation) {
            FlowStats stats = FlowStats.of(observation.flow());
            if (stats == null || stats.medianMagnitude < config.cameraShiftPx() * 0.5
                    || stats.angleVariance < config.cameraShakeAngleVariance()) {
                streak = 0;
                return List.of();
            }
            streak++;
            if (streak < config.cameraFrames()) {
                return List.of();
            }
            double confidence = Math.min(1.0, stats.angleVariance);
            return List.of(Event.of(EventType.CAMERA_SHAKE, observation.frameId(),
                    observation.timestampNanos(), List.of(), Severity.MEDIUM, confidence, id(),
                    RuleSupport.evidence(observation.frameId(),
                            new Rect(0, 0, observation.width(), observation.height()), null,
                            Map.of("angleVariance", stats.angleVariance,
                                    "medianMagnitude", stats.medianMagnitude,
                                    "meanMagnitude", stats.magnitude, "points", stats.count)),
                    RuleSupport.scope("camera-shake")));
        }
    }

    /** Foreground covers almost the whole frame for several frames. */
    public static final class CameraObscuredRule implements EventRule {
        private final EventConfig config;
        private int streak;

        public CameraObscuredRule(EventConfig config) {
            this.config = config;
        }

        @Override
        public String id() {
            return "camera-obscured";
        }

        @Override
        public EventType type() {
            return EventType.CAMERA_OBSCURED;
        }

        @Override
        public List<Event> onFrame(FrameObservation observation) {
            if (observation.segmentation() == null) {
                return List.of();
            }
            float score = observation.sceneChangeScore();
            if (score < config.obscuredCoverage()) {
                streak = 0;
                return List.of();
            }
            streak++;
            if (streak < config.cameraFrames()) {
                return List.of();
            }
            return List.of(Event.of(EventType.CAMERA_OBSCURED, observation.frameId(),
                    observation.timestampNanos(), List.of(), Severity.HIGH,
                    Math.min(1.0, score), id(),
                    RuleSupport.evidence(observation.frameId(),
                            new Rect(0, 0, observation.width(), observation.height()),
                            observation.foreground(), Map.of("coverage", score)),
                    RuleSupport.scope("camera-obscured")));
        }
    }

    /** Abrupt foreground-coverage change between consecutive frames. */
    public static final class SceneChangeRule implements EventRule {
        private final EventConfig config;
        private float previous = Float.NaN;

        public SceneChangeRule(EventConfig config) {
            this.config = config;
        }

        @Override
        public String id() {
            return "scene-change";
        }

        @Override
        public EventType type() {
            return EventType.SCENE_CHANGE;
        }

        @Override
        public List<Event> onFrame(FrameObservation observation) {
            if (observation.segmentation() == null) {
                return List.of();
            }
            float current = observation.sceneChangeScore();
            float before = previous;
            previous = current;
            if (Float.isNaN(before)) {
                return List.of();
            }
            double delta = Math.abs(current - before);
            if (delta < config.sceneChangeDelta()) {
                return List.of();
            }
            double confidence = Math.min(1.0, delta / (2.0 * config.sceneChangeDelta()));
            return List.of(Event.of(EventType.SCENE_CHANGE, observation.frameId(),
                    observation.timestampNanos(), List.of(), Severity.MEDIUM, confidence, id(),
                    RuleSupport.evidence(observation.frameId(),
                            new Rect(0, 0, observation.width(), observation.height()),
                            null, Map.of("previous", before, "current", current,
                                    "delta", delta)),
                    RuleSupport.scope("scene-change")));
        }
    }

    private static final class FlowStats {
        private final double meanDx;
        private final double meanDy;
        private final double magnitude;
        private final double medianMagnitude;
        private final double medianDx;
        private final double medianDy;
        private final double shiftMagnitude;
        private final double inlierRatio;
        private final double angleVariance;
        private final int count;

        private FlowStats(double meanDx, double meanDy, double magnitude,
                          double medianMagnitude, double medianDx, double medianDy,
                          double shiftMagnitude, double inlierRatio,
                          double angleVariance, int count) {
            this.meanDx = meanDx;
            this.meanDy = meanDy;
            this.magnitude = magnitude;
            this.medianMagnitude = medianMagnitude;
            this.medianDx = medianDx;
            this.medianDy = medianDy;
            this.shiftMagnitude = shiftMagnitude;
            this.inlierRatio = inlierRatio;
            this.angleVariance = angleVariance;
            this.count = count;
        }

        private static FlowStats of(FlowEstimation estimation) {
            if (estimation == null || estimation.points().isEmpty()) {
                return null;
            }
            List<Point2D> points = estimation.points();
            List<FlowStatus> statuses = estimation.status();
            int valid = 0;
            double sumX = 0.0;
            double sumY = 0.0;
            double unitX = 0.0;
            double unitY = 0.0;
            double[] dxs = new double[points.size()];
            double[] dys = new double[points.size()];
            double[] magnitudes = new double[points.size()];
            for (int i = 0; i < points.size(); i++) {
                if (statuses.get(i) != FlowStatus.OK) {
                    continue;
                }
                Point2D point = points.get(i);
                int x = Math.round(point.x());
                int y = Math.round(point.y());
                double dx = estimation.field().dxAt(x, y);
                double dy = estimation.field().dyAt(x, y);
                dxs[valid] = dx;
                dys[valid] = dy;
                sumX += dx;
                sumY += dy;
                double norm = Math.hypot(dx, dy);
                magnitudes[valid] = norm;
                if (norm > 1e-6) {
                    unitX += dx / norm;
                    unitY += dy / norm;
                }
                valid++;
            }
            if (valid < 4) {
                return null;
            }
            double medianDx = median(dxs, valid);
            double medianDy = median(dys, valid);
            double shiftMagnitude = Math.hypot(medianDx, medianDy);
            double tolerance = Math.max(1.0, 0.2 * shiftMagnitude);
            int inliers = 0;
            for (int i = 0; i < valid; i++) {
                if (Math.hypot(dxs[i] - medianDx, dys[i] - medianDy) <= tolerance) {
                    inliers++;
                }
            }
            java.util.Arrays.sort(magnitudes, 0, valid);
            double medianMagnitude = magnitudes[valid / 2];
            double meanDx = sumX / valid;
            double meanDy = sumY / valid;
            double resultant = Math.hypot(unitX, unitY) / valid;
            double variance = Math.max(0.0, 1.0 - Math.min(1.0, resultant));
            return new FlowStats(meanDx, meanDy, Math.hypot(meanDx, meanDy),
                    medianMagnitude, medianDx, medianDy, shiftMagnitude,
                    inliers / (double) valid, variance, valid);
        }

        private static double median(double[] values, int length) {
            double[] copy = java.util.Arrays.copyOf(values, length);
            java.util.Arrays.sort(copy);
            return copy[length / 2];
        }
    }
}
