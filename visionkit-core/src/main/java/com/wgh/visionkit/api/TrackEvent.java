package com.wgh.visionkit.api;

public record TrackEvent(TrackEventType type, int trackId,
                         long frameId, long timestampNanos) {
}
