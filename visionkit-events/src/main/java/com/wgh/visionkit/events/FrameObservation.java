package com.wgh.visionkit.events;

import com.wgh.visionkit.api.Detection;
import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.api.Mask;
import com.wgh.visionkit.api.Track;
import com.wgh.visionkit.api.TrackEvent;
import com.wgh.visionkit.flow.FlowEstimation;
import com.wgh.visionkit.layout.LayoutInput;
import com.wgh.visionkit.segmentation.Blob;
import com.wgh.visionkit.segmentation.SegmentationResult;

import java.util.List;

/**
 * Structured facts for one frame, fed to {@link EventEngine}. The event layer
 * never touches pixels or decoders; every field is already computed by the
 * core algorithms (or by the caller's own detector).
 */
public final class FrameObservation {
    private final long frameId;
    private final long timestampNanos;
    private final int width;
    private final int height;
    private final List<Detection> detections;
    private final List<Track> tracks;
    private final List<TrackEvent> trackEvents;
    private final SegmentationResult segmentation;
    private final FlowEstimation flow;
    private final LayoutInput layout;
    private final Double defectScore;
    private final List<Blob> defectBlobs;
    private final Mask defectMask;

    private FrameObservation(Builder builder) {
        this.frameId = builder.frameId;
        this.timestampNanos = builder.timestampNanos;
        this.width = builder.width;
        this.height = builder.height;
        this.detections = List.copyOf(builder.detections);
        this.tracks = List.copyOf(builder.tracks);
        this.trackEvents = List.copyOf(builder.trackEvents);
        this.segmentation = builder.segmentation;
        this.flow = builder.flow;
        this.layout = builder.layout;
        this.defectScore = builder.defectScore;
        this.defectBlobs = List.copyOf(builder.defectBlobs);
        this.defectMask = builder.defectMask;
    }

    public static Builder builder(long frameId, long timestampNanos, int width, int height) {
        if (frameId < 0) {
            throw new InvalidInputException("frameId must be >= 0");
        }
        if (width <= 0 || height <= 0) {
            throw new InvalidInputException("width/height must be positive");
        }
        return new Builder(frameId, timestampNanos, width, height);
    }

    public long frameId() {
        return frameId;
    }

    public long timestampNanos() {
        return timestampNanos;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public List<Detection> detections() {
        return detections;
    }

    public List<Track> tracks() {
        return tracks;
    }

    public List<TrackEvent> trackEvents() {
        return trackEvents;
    }

    public SegmentationResult segmentation() {
        return segmentation;
    }

    public Mask foreground() {
        return segmentation == null ? null : segmentation.foreground();
    }

    public float sceneChangeScore() {
        return segmentation == null ? 0f : segmentation.sceneChangeScore();
    }

    public FlowEstimation flow() {
        return flow;
    }

    public LayoutInput layout() {
        return layout;
    }

    public Double defectScore() {
        return defectScore;
    }

    public List<Blob> defectBlobs() {
        return defectBlobs;
    }

    public Mask defectMask() {
        return defectMask;
    }

    public static final class Builder {
        private final long frameId;
        private final long timestampNanos;
        private final int width;
        private final int height;
        private List<Detection> detections = List.of();
        private List<Track> tracks = List.of();
        private List<TrackEvent> trackEvents = List.of();
        private SegmentationResult segmentation;
        private FlowEstimation flow;
        private LayoutInput layout;
        private Double defectScore;
        private List<Blob> defectBlobs = List.of();
        private Mask defectMask;

        private Builder(long frameId, long timestampNanos, int width, int height) {
            this.frameId = frameId;
            this.timestampNanos = timestampNanos;
            this.width = width;
            this.height = height;
        }

        public Builder detections(List<Detection> value) {
            this.detections = value == null ? List.of() : value;
            return this;
        }

        public Builder tracks(List<Track> value) {
            this.tracks = value == null ? List.of() : value;
            return this;
        }

        public Builder trackEvents(List<TrackEvent> value) {
            this.trackEvents = value == null ? List.of() : value;
            return this;
        }

        public Builder segmentation(SegmentationResult value) {
            this.segmentation = value;
            return this;
        }

        public Builder flow(FlowEstimation value) {
            this.flow = value;
            return this;
        }

        public Builder layout(LayoutInput value) {
            this.layout = value;
            return this;
        }

        public Builder defect(Double score, List<Blob> blobs, Mask mask) {
            this.defectScore = score;
            this.defectBlobs = blobs == null ? List.of() : blobs;
            this.defectMask = mask;
            return this;
        }

        public FrameObservation build() {
            return new FrameObservation(this);
        }
    }
}
