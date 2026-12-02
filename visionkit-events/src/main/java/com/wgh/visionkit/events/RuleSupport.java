package com.wgh.visionkit.events;

import com.wgh.visionkit.api.Detection;
import com.wgh.visionkit.api.Mask;
import com.wgh.visionkit.api.Point2D;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.api.Track;
import com.wgh.visionkit.segmentation.Blob;
import com.wgh.visionkit.segmentation.SegmentationResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Small geometric/statistical helpers shared by the built-in rules. */
final class RuleSupport {
    private RuleSupport() {
    }

    static Point2D center(Track track) {
        return track.bbox().center();
    }

    static boolean inside(Rect rect, Point2D point) {
        return rect.contains(point.x(), point.y());
    }

    static double distance(Point2D a, Point2D b) {
        return Math.hypot(a.x() - b.x(), a.y() - b.y());
    }

    static double angleDegrees(double dx, double dy) {
        return Math.toDegrees(Math.atan2(dy, dx));
    }

    /** Minimal absolute angle difference in {@code [0,180]}. */
    static double angleDifference(double first, double second) {
        double difference = Math.abs(first - second) % 360.0;
        return difference > 180.0 ? 360.0 - difference : difference;
    }

    static double coverage(Mask mask, Rect region) {
        if (mask == null || region == null) {
            return 0.0;
        }
        int x1 = Math.max(0, (int) Math.floor(region.x1()));
        int y1 = Math.max(0, (int) Math.floor(region.y1()));
        int x2 = Math.min(mask.width(), (int) Math.ceil(region.x2()));
        int y2 = Math.min(mask.height(), (int) Math.ceil(region.y2()));
        if (x2 <= x1 || y2 <= y1) {
            return 0.0;
        }
        int foreground = 0;
        for (int y = y1; y < y2; y++) {
            for (int x = x1; x < x2; x++) {
                if (mask.get(x, y)) {
                    foreground++;
                }
            }
        }
        return foreground / (double) ((x2 - x1) * (y2 - y1));
    }

    static List<Blob> blobsIn(SegmentationResult segmentation, Rect region) {
        if (segmentation == null || region == null) {
            return List.of();
        }
        List<Blob> selected = new ArrayList<>();
        for (Blob blob : segmentation.blobs()) {
            if (region.contains(blob.centroid().x(), blob.centroid().y())) {
                selected.add(blob);
            }
        }
        return selected;
    }

    static Track trackById(List<Track> tracks, int id) {
        for (Track track : tracks) {
            if (track.trackId() == id) {
                return track;
            }
        }
        return null;
    }

    static Rect union(List<Track> tracks, List<Integer> ids) {
        float x1 = Float.MAX_VALUE;
        float y1 = Float.MAX_VALUE;
        float x2 = -Float.MAX_VALUE;
        float y2 = -Float.MAX_VALUE;
        boolean any = false;
        for (Track track : tracks) {
            if (ids.contains(track.trackId())) {
                Rect box = track.bbox();
                x1 = Math.min(x1, box.x1());
                y1 = Math.min(y1, box.y1());
                x2 = Math.max(x2, box.x2());
                y2 = Math.max(y2, box.y2());
                any = true;
            }
        }
        return any ? new Rect(x1, y1, x2, y2) : null;
    }

    static Evidence evidence(long frameId, Rect region, Mask mask, Map<String, Object> values) {
        return new Evidence(frameId, region, mask, values);
    }

    static Map<String, String> notes(String key, String value) {
        return Map.of(key, value);
    }

    static Map<String, String> scope(String scope) {
        return Map.of("scope", scope);
    }

    static double mean(double[] values) {
        double sum = 0.0;
        for (double value : values) {
            sum += value;
        }
        return sum / values.length;
    }

    static double std(double[] values, double mean) {
        double sum = 0.0;
        for (double value : values) {
            double diff = value - mean;
            sum += diff * diff;
        }
        return Math.sqrt(sum / values.length);
    }

    static Detection detectionOf(Track track) {
        return new Detection(track.bbox().x1(), track.bbox().y1(), track.bbox().x2(),
                track.bbox().y2(), track.score(), track.classId());
    }
}
