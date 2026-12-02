package com.wgh.visionkit.task;

import com.wgh.visionkit.api.BackendInfo;
import com.wgh.visionkit.api.Detection;
import com.wgh.visionkit.api.FrameSequence;
import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.Point2D;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.api.Track;
import com.wgh.visionkit.api.TrackState;
import com.wgh.visionkit.api.VisionException;
import com.wgh.visionkit.events.Event;
import com.wgh.visionkit.events.EventEngine;
import com.wgh.visionkit.events.FrameObservation;
import com.wgh.visionkit.flow.FlowConfig;
import com.wgh.visionkit.flow.FlowEstimation;
import com.wgh.visionkit.flow.FlowStatus;
import com.wgh.visionkit.flow.LucasKanadeFlow;
import com.wgh.visionkit.image.ImageOps;
import com.wgh.visionkit.media.MediaInputs;
import com.wgh.visionkit.media.VideoFrameSequence;
import com.wgh.visionkit.media.VideoSourceConfig;
import com.wgh.visionkit.mot.MotConfig;
import com.wgh.visionkit.mot.MotResult;
import com.wgh.visionkit.mot.MotTracker;
import com.wgh.visionkit.segmentation.Blob;
import com.wgh.visionkit.segmentation.Mog2Config;
import com.wgh.visionkit.segmentation.Mog2ForegroundSegmenter;
import com.wgh.visionkit.segmentation.SegmentationResult;
import com.wgh.visionkit.temporal.ChangePointConfig;
import com.wgh.visionkit.temporal.ChangePointDetector;
import com.wgh.visionkit.temporal.ChangePointResult;
import com.wgh.visionkit.temporal.CostModel;
import com.wgh.visionkit.temporal.FeatureSeries;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Streaming video pipeline: decode -> foreground -> track -> flow -> events -> change points. */
final class VideoPipeline {
    private VideoPipeline() {
    }

    static AnalysisResult analyze(Path file, AnalysisOptions options, long startNanos,
                                  long heapBefore) {
        List<AnalysisWarning> warnings = new ArrayList<>();
        VideoSourceConfig config = new VideoSourceConfig(options.maxFrames(),
                options.sampleRate(), () -> options.cancellationToken().isCancelled());
        try (VideoFrameSequence sequence = MediaInputs.openVideo(file, config)) {
            return analyzeSequence(sequence, options, startNanos, heapBefore, warnings,
                    sequence.container(), sequence.codec());
        }
    }

    static AnalysisResult analyze(FrameSequence frames, AnalysisOptions options, long startNanos,
                                  long heapBefore) {
        return analyzeSequence(frames, options, startNanos, heapBefore, new ArrayList<>(),
                "frames", "unknown");
    }

    static AnalysisResult analyze(VideoFrameSequence sequence, AnalysisOptions options,
                                  long startNanos, long heapBefore) {
        return analyzeSequence(sequence, options, startNanos, heapBefore, new ArrayList<>(),
                sequence.container(), sequence.codec());
    }

    private static AnalysisResult analyzeSequence(FrameSequence frames, AnalysisOptions options,
                                                  long startNanos, long heapBefore,
                                                  List<AnalysisWarning> warnings,
                                                  String container, String codec) {
        List<Event> events = new ArrayList<>();
        List<TaskEvidence> evidence = new ArrayList<>();
        Map<String, Object> artifacts = new LinkedHashMap<>();
        int framesProcessed = 0;
        int framesDecoded = 0;
        long peakHeap = 0;
        boolean cancelled = false;
        ParamDeriver.Params params = null;
        Mog2ForegroundSegmenter segmenter = null;
        MotTracker tracker = null;
        EventEngine engine = null;
        LucasKanadeFlow flowEstimator = null;
        List<Point2D> flowPoints = null;
        FlowConfig flowConfig = null;
        ImageFrame previous = null;
        List<double[]> features = new ArrayList<>();
        List<Long> timestamps = new ArrayList<>();
        int maxTracks = 0;
        int skippedBlobs = 0;
        int maskEvidence = 0;
        boolean exhausted = false;
        Map<Integer, Appearance.Features> trackFeatures = new LinkedHashMap<>();
        int appearanceStride = 0;
        int maxMasks = options.overrides().maxEvidenceMasks() != null
                ? options.overrides().maxEvidenceMasks() : Math.min(16, options.maxEvidence());

        try {
            if (!frames.next()) {
                warnings.add(AnalysisWarning.of("NO_FRAMES", "input contains no decodable frames"));
                return emptyResult(options, warnings, startNanos, heapBefore, container, codec);
            }
            ImageFrame first = frames.current();
            framesDecoded++;
            long totalFrames = frames.meta().totalFrames();
            long emittable = totalFrames <= 0 ? -1
                    : (totalFrames + options.sampleRate() - 1) / options.sampleRate();
            params = ParamDeriver.derive(first, frames.meta().fps(), options.overrides(),
                    warnings);
            segmenter = new Mog2ForegroundSegmenter(new Mog2Config(500, params.varThreshold,
                    true, params.learningRate, params.minBlobArea, 0, false));
            tracker = new MotTracker(new MotConfig(params.maxAge, 3, params.iouThreshold,
                    0.1f, true, false, 1024));
            engine = new EventEngine(options.eventConfig());
            appearanceStride = options.collectAppearance()
                    ? Math.max(1, (int) Math.round(frames.meta().fps() / 3.0)) : 0;
            if (options.computeFlow()) {
                flowEstimator = new LucasKanadeFlow();
                flowConfig = new FlowConfig(3, params.flowWindow, 10, 1e-3);
                flowPoints = gridPoints(first.width(), first.height(), params.minBlobArea);
                if (flowPoints.size() < 4) {
                    flowEstimator = null;
                    warnings.add(AnalysisWarning.of("FLOW_DISABLED",
                            "frame is too small for a 4-point flow grid"));
                }
            }

            ImageFrame current = first;
            while (true) {
                if (options.cancellationToken().isCancelled()) {
                    cancelled = true;
                    break;
                }
                FrameOutcome outcome = processFrame(current, previous, segmenter, tracker,
                        engine, flowEstimator, flowConfig, flowPoints, params, options,
                        evidence, maskEvidence, maxMasks, trackFeatures, appearanceStride);
                maskEvidence = outcome.maskEvidence;
                events.addAll(outcome.events);
                maxTracks = Math.max(maxTracks, outcome.trackCount);
                skippedBlobs += outcome.skippedBlobs;
                features.add(outcome.features);
                timestamps.add(current.timestampNanos());
                framesProcessed++;
                if (framesProcessed % 10 == 0) {
                    peakHeap = Math.max(peakHeap, usedHeap() - heapBefore);
                }
                if (framesProcessed >= options.maxFrames()) {
                    exhausted = emittable > 0 && framesProcessed >= emittable;
                    break;
                }
                // Copy before advancing: the sequence reuses its frame buffer.
                if (options.computeFlow()) {
                    previous = ImageOps.copy(current);
                }
                if (!frames.next()) {
                    exhausted = true;
                    break;
                }
                framesDecoded++;
                current = frames.current();
            }
            events.addAll(engine.finish());
        } finally {
            if (segmenter != null) {
                segmenter.close();
            }
            if (tracker != null) {
                tracker.close();
            }
        }

        boolean tokenCancelled = cancelled || (frames instanceof VideoFrameSequence sequence
                && sequence.cancelled());
        if (tokenCancelled) {
            warnings.add(AnalysisWarning.of("CANCELLED",
                    "analysis stopped by the cancellation token after " + framesProcessed
                            + " frames"));
        }
        if (framesProcessed >= options.maxFrames() && !cancelled && !exhausted) {
            warnings.add(new AnalysisWarning("FRAME_BUDGET",
                    "maxFrames=" + options.maxFrames() + " reached; the result is partial",
                    framesProcessed - 1, Map.of("maxFrames", options.maxFrames())));
        }
        if (skippedBlobs > 0) {
            warnings.add(AnalysisWarning.of("LARGE_BLOBS_SKIPPED",
                    skippedBlobs + " blobs larger than half the frame were ignored as "
                            + "background/camera changes"));
        }

        ChangePointResult changePoints = null;
        if (features.size() >= 4) {
            try {
                int columns = features.get(0).length;
                double[][] matrix = new double[features.size()][];
                long[] ts = new long[timestamps.size()];
                for (int i = 0; i < features.size(); i++) {
                    matrix[i] = features.get(i);
                    ts[i] = timestamps.get(i);
                }
                int minSegment = Math.max(2, (int) Math.round(frames.meta().fps() / 10.0));
                ChangePointConfig config = new ChangePointConfig(10.0 * columns, minSegment,
                        CostModel.L2, 100);
                changePoints = new ChangePointDetector().detect(FeatureSeries.of(matrix, ts),
                        config);
                artifacts.put("changePoints", changePoints);
                for (var point : changePoints.changePoints()) {
                    if (evidence.size() >= options.maxEvidence()) {
                        break;
                    }
                    evidence.add(new TaskEvidence(point.index(), point.timestamp(),
                            "change-point", null, null,
                            Map.of("score", point.score())));
                }
            } catch (VisionException e) {
                warnings.add(AnalysisWarning.of("CHANGE_POINTS_UNAVAILABLE", e.getMessage()));
            }
        } else {
            warnings.add(AnalysisWarning.of("CHANGE_POINTS_UNAVAILABLE",
                    "need at least 4 frames for change-point detection"));
        }

        if (params != null) {
            Map<String, Object> paramsUsed = params.asMap();
            paramsUsed.put("capability", "analyzeVideo");
            paramsUsed.put("maxFrames", options.maxFrames());
            paramsUsed.put("sampleRate", options.sampleRate());
            paramsUsed.put("eventRules", engine == null ? 0 : engine.rules().size());
            paramsUsed.put("appearanceStride", appearanceStride);
            artifacts.put("eventCount", events.size());
            artifacts.put("trackFeatures", trackFeatures);
            long elapsed = (System.nanoTime() - startNanos) / 1_000_000L;
            long heapAfter = usedHeap();
            peakHeap = Math.max(peakHeap, heapAfter - heapBefore);
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("container", container);
            details.put("codec", codec);
            details.put("maxTracks", maxTracks);
            details.put("events", events.size());
            details.put("evidence", evidence.size());
            details.put("changePoints", changePoints == null ? 0
                    : changePoints.changePoints().size());
            AnalysisDiagnostics diagnostics = new AnalysisDiagnostics(framesDecoded,
                    framesProcessed, elapsed, Math.max(0, peakHeap),
                    BackendInfo.pureJava().name(), tokenCancelled, details);
            artifacts.put("eventRules", engine == null ? List.of() : engine.rules().size());
            return new AnalysisResult("video", events, evidence, paramsUsed, warnings,
                    diagnostics, artifacts);
        }
        return emptyResult(options, warnings, startNanos, heapBefore, container, codec);
    }

    private static FrameOutcome processFrame(ImageFrame frame, ImageFrame previous,
                                             Mog2ForegroundSegmenter segmenter,
                                             MotTracker tracker, EventEngine engine,
                                             LucasKanadeFlow flowEstimator, FlowConfig flowConfig,
                                             List<Point2D> flowPoints, ParamDeriver.Params params,
                                             AnalysisOptions options, List<TaskEvidence> evidence,
                                             int maskEvidence, int maxMasks,
                                             Map<Integer, Appearance.Features> trackFeatures,
                                             int appearanceStride) {
        SegmentationResult segmentation = segmenter.update(frame);
        List<Detection> detections = new ArrayList<>();
        int skipped = 0;
        double frameArea = (double) frame.width() * frame.height();
        for (Blob blob : segmentation.blobs()) {
            if (blob.area() > frameArea * 0.5) {
                skipped++;
                continue;
            }
            float score = (float) Math.min(1.0, 0.6 + 0.4 * Math.min(1.0,
                    blob.area() / (4.0 * Math.max(1, params.minBlobArea))));
            detections.add(new Detection(blob.bbox().x1(), blob.bbox().y1(),
                    blob.bbox().x2(), blob.bbox().y2(), score, -1));
        }
        MotResult motResult = tracker.update(frame.frameId(), frame.timestampNanos(), detections,
                frame);
        if (appearanceStride > 0 && frame.frameId() % appearanceStride == 0) {
            for (Track track : motResult.tracks()) {
                if (track.state() == TrackState.CONFIRMED) {
                    Appearance.Features features = Appearance.extract(frame, track.bbox(),
                            "video", frame.frameId());
                    trackFeatures.merge(track.trackId(), features,
                            (first, second) -> second.areaRatio() >= first.areaRatio()
                                    ? second : first);
                }
            }
        }
        FlowEstimation flow = null;
        if (flowEstimator != null && previous != null) {
            flow = flowEstimator.estimateDetailed(previous, frame, flowPoints, flowConfig);
        }
        FrameObservation observation = FrameObservation.builder(frame.frameId(),
                        frame.timestampNanos(), frame.width(), frame.height())
                .detections(detections)
                .tracks(motResult.tracks())
                .trackEvents(motResult.events())
                .segmentation(segmentation)
                .flow(flow)
                .build();
        List<Event> events = engine.accept(observation);
        for (Event event : events) {
            if (evidence.size() >= options.maxEvidence()) {
                break;
            }
            com.wgh.visionkit.api.Mask mask = event.evidence() == null
                    ? null : event.evidence().mask();
            if (mask != null && maskEvidence >= maxMasks) {
                mask = null;
            } else if (mask != null) {
                mask = mask.copy();
                maskEvidence++;
            }
            Rect region = event.evidence() == null ? null : event.evidence().region();
            evidence.add(new TaskEvidence(event.startFrame(), event.startTimeNanos(),
                    "event-" + event.type().name(), region, mask,
                    Map.of("eventId", event.eventId(), "severity", event.severity().name(),
                            "confidence", event.confidence(),
                            "rules", event.ruleIds().toString())));
        }
        double[] row = {segmentation.sceneChangeScore(), motResult.tracks().size(),
                flowMagnitude(flow), detections.size()};
        return new FrameOutcome(events, motResult.tracks().size(), skipped, row, maskEvidence);
    }

    private static List<Point2D> gridPoints(int width, int height, int minBlobArea) {
        int step = Math.max(16, Math.min(48, Math.min(width, height) / 12));
        List<Point2D> points = new ArrayList<>();
        for (int y = step / 2; y < height - 1; y += step) {
            for (int x = step / 2; x < width - 1; x += step) {
                points.add(new Point2D(x, y));
            }
        }
        return points;
    }

    private static double flowMagnitude(FlowEstimation flow) {
        if (flow == null) {
            return 0.0;
        }
        double sum = 0.0;
        int valid = 0;
        for (int i = 0; i < flow.points().size(); i++) {
            if (flow.status().get(i) != FlowStatus.OK) {
                continue;
            }
            Point2D point = flow.points().get(i);
            int x = Math.round(point.x());
            int y = Math.round(point.y());
            sum += Math.hypot(flow.field().dxAt(x, y), flow.field().dyAt(x, y));
            valid++;
        }
        return valid == 0 ? 0.0 : sum / valid;
    }

    private static AnalysisResult emptyResult(AnalysisOptions options,
                                              List<AnalysisWarning> warnings, long startNanos,
                                              long heapBefore, String container, String codec) {
        long elapsed = (System.nanoTime() - startNanos) / 1_000_000L;
        return new AnalysisResult("video", List.of(), List.of(), Map.of("capability",
                "analyzeVideo"), warnings,
                new AnalysisDiagnostics(0, 0, elapsed, Math.max(0, usedHeap() - heapBefore),
                        BackendInfo.pureJava().name(), false,
                        Map.of("container", container, "codec", codec)),
                Map.of());
    }

    private static long usedHeap() {
        Runtime runtime = Runtime.getRuntime();
        return runtime.totalMemory() - runtime.freeMemory();
    }

    private record FrameOutcome(List<Event> events, int trackCount, int skippedBlobs,
                                double[] features, int maskEvidence) {
    }
}
