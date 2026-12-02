package com.wgh.visionkit.api;

public record Track(int trackId, Rect bbox, float score, int classId,
                    TrackState state, int age, int hits, long lastSeenNanos) {
}
