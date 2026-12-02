package com.wgh.visionkit.mot;

import com.wgh.visionkit.api.Track;
import com.wgh.visionkit.api.TrackEvent;

import java.util.List;

public record MotResult(List<Track> tracks, List<TrackEvent> events, int droppedDetections) {
    public MotResult {
        tracks = List.copyOf(tracks);
        events = List.copyOf(events);
    }
}
