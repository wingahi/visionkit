package com.wgh.visionkit.events;

import com.wgh.visionkit.api.Point2D;
import com.wgh.visionkit.api.Track;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Per-rule track motion memory. Rules that need velocity keep their own
 * instance so they stay independent and deterministic.
 */
final class TrackHistory {
    record Sample(long frameId, long timestampNanos, float cx, float cy, float w, float h) {
    }

    private final int capacity;
    private final Map<Integer, Deque<Sample>> history = new HashMap<>();

    TrackHistory(int capacity) {
        this.capacity = Math.max(2, capacity);
    }

    void update(FrameObservation observation) {
        for (Track track : observation.tracks()) {
            Point2D center = track.bbox().center();
            Deque<Sample> samples = history.computeIfAbsent(track.trackId(),
                    ignored -> new ArrayDeque<>());
            samples.addLast(new Sample(observation.frameId(), observation.timestampNanos(),
                    center.x(), center.y(), track.bbox().width(), track.bbox().height()));
            while (samples.size() > capacity) {
                samples.removeFirst();
            }
        }
    }

    Sample latest(int trackId) {
        Deque<Sample> samples = history.get(trackId);
        return samples == null || samples.isEmpty() ? null : samples.peekLast();
    }

    Sample previous(int trackId) {
        Deque<Sample> samples = history.get(trackId);
        if (samples == null || samples.size() < 2) {
            return null;
        }
        var iterator = samples.descendingIterator();
        iterator.next();
        return iterator.next();
    }

    /** Samples in oldest-to-newest order. */
    List<Sample> recent(int trackId) {
        Deque<Sample> samples = history.get(trackId);
        return samples == null ? List.of() : new ArrayList<>(samples);
    }

    double speed(int trackId) {
        Sample latest = latest(trackId);
        Sample previous = previous(trackId);
        if (latest == null || previous == null) {
            return 0.0;
        }
        long frames = Math.max(1, latest.frameId - previous.frameId);
        return Math.hypot(latest.cx - previous.cx, latest.cy - previous.cy) / frames;
    }

    /** Last-step velocity in pixels per frame as {@code {vx, vy}}. */
    double[] velocity(int trackId) {
        Sample latest = latest(trackId);
        Sample previous = previous(trackId);
        if (latest == null || previous == null) {
            return new double[]{0.0, 0.0};
        }
        long frames = Math.max(1, latest.frameId - previous.frameId);
        return new double[]{(latest.cx - previous.cx) / frames,
                (latest.cy - previous.cy) / frames};
    }

    double velocityAngle(int trackId) {
        Sample latest = latest(trackId);
        Sample previous = previous(trackId);
        if (latest == null || previous == null) {
            return 0.0;
        }
        double dx = latest.cx - previous.cx;
        double dy = latest.cy - previous.cy;
        if (Math.hypot(dx, dy) < 1e-6) {
            return 0.0;
        }
        return RuleSupport.angleDegrees(dx, dy);
    }

    /** Average velocity angle over the last {@code window} samples. */
    double meanAngle(int trackId, int window) {
        List<Sample> samples = recent(trackId);
        if (samples.size() < 2) {
            return 0.0;
        }
        int from = Math.max(1, samples.size() - window);
        double sumX = 0.0;
        double sumY = 0.0;
        for (int i = from; i < samples.size(); i++) {
            Sample a = samples.get(i - 1);
            Sample b = samples.get(i);
            long frames = Math.max(1, b.frameId - a.frameId);
            sumX += (b.cx - a.cx) / frames;
            sumY += (b.cy - a.cy) / frames;
        }
        if (Math.hypot(sumX, sumY) < 1e-6) {
            return 0.0;
        }
        return RuleSupport.angleDegrees(sumX, sumY);
    }

    int size(int trackId) {
        Deque<Sample> samples = history.get(trackId);
        return samples == null ? 0 : samples.size();
    }
}
