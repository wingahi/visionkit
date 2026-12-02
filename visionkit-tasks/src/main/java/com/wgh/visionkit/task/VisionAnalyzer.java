package com.wgh.visionkit.task;

import com.wgh.visionkit.api.BackendInfo;
import com.wgh.visionkit.api.FrameSequence;
import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.api.LayoutWarning;
import com.wgh.visionkit.api.VisionException;
import com.wgh.visionkit.events.Event;
import com.wgh.visionkit.image.ImageOps;
import com.wgh.visionkit.layout.LayoutInput;
import com.wgh.visionkit.layout.LayoutResult;
import com.wgh.visionkit.layout.PageLayout;
import com.wgh.visionkit.media.MediaInputs;
import com.wgh.visionkit.media.MediaType;
import com.wgh.visionkit.media.PdfDocumentSource;
import com.wgh.visionkit.media.VideoFrameSequence;
import com.wgh.visionkit.media.VideoSourceConfig;

import java.io.BufferedInputStream;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Task-level facade. Callers provide a file, stream or text; the facade derives
 * parameters, decodes media, dispatches the core algorithms and returns events,
 * evidence, diagnostics, {@code paramsUsed} and warnings.
 *
 * <p>All methods are offline, pure Java and thread-safe: each call creates its
 * own algorithm instances. A single call should not be shared between threads,
 * but separate calls may run concurrently.</p>
 */
public final class VisionAnalyzer {

    // ------------------------------------------------------------- analysis

    public AnalysisResult analyzeImage(Path file, AnalysisOptions options) {
        AnalysisOptions opts = options == null ? AnalysisOptions.defaults() : options;
        long start = System.nanoTime();
        long heap = usedHeap();
        MediaType type = MediaInputs.detectType(file);
        if (type == MediaType.PDF) {
            return analyzePdf(file, opts, start, heap);
        }
        if (type == MediaType.VIDEO) {
            throw new InvalidInputException("input is a video; use analyzeVideo");
        }
        ImageFrame frame = MediaInputs.readImage(file);
        return ImagePipeline.analyze(frame, null, "image", true, opts, start, heap);
    }

    public AnalysisResult analyzeImage(InputStream stream, String name, AnalysisOptions options) {
        AnalysisOptions opts = options == null ? AnalysisOptions.defaults() : options;
        long start = System.nanoTime();
        long heap = usedHeap();
        BufferedInputStream buffered = new BufferedInputStream(stream);
        buffered.mark(64);
        byte[] head;
        try {
            head = buffered.readNBytes(16);
            buffered.reset();
        } catch (Exception e) {
            throw new VisionException(com.wgh.visionkit.api.ErrorCode.INVALID_INPUT,
                    "cannot inspect stream: " + e.getMessage(),
                    Map.of("name", name == null ? "stream" : name), false, e);
        }
        MediaType type = MediaInputs.detectType(head, head.length);
        if (type == MediaType.PDF) {
            try (PdfDocumentSource pdf = MediaInputs.openPdf(buffered, name)) {
                return analyzePdfDocument(pdf, opts, start, heap);
            }
        }
        if (type == MediaType.VIDEO) {
            throw new InvalidInputException("input is a video; use analyzeVideo");
        }
        ImageFrame frame = MediaInputs.readImage(buffered, name);
        return ImagePipeline.analyze(frame, null, "image", true, opts, start, heap);
    }

    public AnalysisResult analyzeVideo(Path file, AnalysisOptions options) {
        AnalysisOptions opts = options == null ? AnalysisOptions.defaults() : options;
        return VideoPipeline.analyze(file, opts, System.nanoTime(), usedHeap());
    }

    public AnalysisResult analyzeVideo(InputStream stream, String name, AnalysisOptions options) {
        AnalysisOptions opts = options == null ? AnalysisOptions.defaults() : options;
        long start = System.nanoTime();
        long heap = usedHeap();
        VideoSourceConfig config = new VideoSourceConfig(opts.maxFrames(), opts.sampleRate(),
                () -> opts.cancellationToken().isCancelled());
        try (VideoFrameSequence sequence = MediaInputs.openVideo(stream, name, config)) {
            return VideoPipeline.analyze(sequence, opts, start, heap);
        }
    }

    /** Analyses a caller-supplied frame sequence; the caller owns and closes it. */
    public AnalysisResult analyzeFrames(FrameSequence frames, AnalysisOptions options) {
        if (frames == null) {
            throw new InvalidInputException("frames is null");
        }
        AnalysisOptions opts = options == null ? AnalysisOptions.defaults() : options;
        return VideoPipeline.analyze(frames, opts, System.nanoTime(), usedHeap());
    }

    public AnalysisResult analyzeText(String text, AnalysisOptions options) {
        AnalysisOptions opts = options == null ? AnalysisOptions.defaults() : options;
        return TextPipeline.analyzeText(text, opts, System.nanoTime(), usedHeap());
    }

    public AnalysisResult analyzeText(Path file, AnalysisOptions options) {
        AnalysisOptions opts = options == null ? AnalysisOptions.defaults() : options;
        return TextPipeline.analyzeFile(file, opts, System.nanoTime(), usedHeap());
    }

    public AnalysisResult analyzeText(InputStream stream, String name, AnalysisOptions options) {
        AnalysisOptions opts = options == null ? AnalysisOptions.defaults() : options;
        try {
            return analyzeText(new String(stream.readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8), opts);
        } catch (Exception e) {
            throw new VisionException(com.wgh.visionkit.api.ErrorCode.INVALID_INPUT,
                    "cannot read text stream: " + e.getMessage(),
                    Map.of("name", name == null ? "stream" : name), false, e);
        }
    }

    // ------------------------------------------------------------------ reid

    public ReIdResult reidentifyImage(Path file, AnalysisOptions options) {
        AnalysisOptions opts = options == null ? AnalysisOptions.defaults() : options;
        long start = System.nanoTime();
        long heap = usedHeap();
        ImageFrame frame = MediaInputs.readImage(file);
        return reidentifyImageFrame(frame, opts, "image-reid", start, heap);
    }

    public ReIdResult reidentifyImage(InputStream stream, String name, AnalysisOptions options) {
        AnalysisOptions opts = options == null ? AnalysisOptions.defaults() : options;
        long start = System.nanoTime();
        long heap = usedHeap();
        ImageFrame frame = MediaInputs.readImage(stream, name);
        return reidentifyImageFrame(frame, opts, "image-reid", start, heap);
    }

    public ReIdResult reidentifyVideo(Path file, AnalysisOptions options) {
        AnalysisOptions opts = options == null ? AnalysisOptions.defaults() : options;
        long start = System.nanoTime();
        long heap = usedHeap();
        AnalysisResult analysis = analyzeVideo(file, opts.withCollectAppearance(true));
        return reidentifyFromAnalysis(analysis, opts, start, heap);
    }

    public ReIdResult reidentifyVideo(InputStream stream, String name, AnalysisOptions options) {
        AnalysisOptions opts = options == null ? AnalysisOptions.defaults() : options;
        long start = System.nanoTime();
        long heap = usedHeap();
        AnalysisResult analysis = analyzeVideo(stream, name, opts.withCollectAppearance(true));
        return reidentifyFromAnalysis(analysis, opts, start, heap);
    }

    // ------------------------------------------------------------- comparison

    public CompareResult compareImages(Path first, Path second, AnalysisOptions options) {
        AnalysisOptions opts = options == null ? AnalysisOptions.defaults() : options;
        long start = System.nanoTime();
        long heap = usedHeap();
        List<AnalysisWarning> warnings = new ArrayList<>();
        ImageFrame a = MediaInputs.readImage(first);
        ImageFrame b = MediaInputs.readImage(second);
        ParamDeriver.Params paramsA = ParamDeriver.derive(ImageOps.gray(a), 0,
                opts.overrides(), warnings);
        List<Appearance.Features> featuresA = ObjectAnalysis.fromImage(a, paramsA, warnings, "A");
        ParamDeriver.Params paramsB = ParamDeriver.derive(ImageOps.gray(b), 0,
                opts.overrides(), warnings);
        List<Appearance.Features> featuresB = ObjectAnalysis.fromImage(b, paramsB, warnings, "B");
        if (a.width() != b.width() || a.height() != b.height()) {
            warnings.add(AnalysisWarning.of("SCALE_MISMATCH",
                    "images have different sizes; pixel shift thresholds are less reliable"));
        }
        double threshold = opts.overrides().matchThreshold() != null
                ? opts.overrides().matchThreshold() : ObjectAnalysis.DEFAULT_MATCH_THRESHOLD;
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("capability", "compareImages");
        params.put("objectsA", featuresA.size());
        params.put("objectsB", featuresB.size());
        params.put("widthA", a.width());
        params.put("heightA", a.height());
        params.put("widthB", b.width());
        params.put("heightB", b.height());
        AnalysisDiagnostics diagnostics = new AnalysisDiagnostics(2, 2,
                (System.nanoTime() - start) / 1_000_000L, Math.max(0, usedHeap() - heap),
                BackendInfo.pureJava().name(), false,
                Map.of("objectsA", featuresA.size(), "objectsB", featuresB.size()));
        return ObjectAnalysis.compare("image-image", featuresA, featuresB,
                ObjectAnalysis.identityIds(featuresA.size()),
                ObjectAnalysis.identityIds(featuresB.size()), Map.of(), Map.of(), List.of(),
                threshold, params, warnings, diagnostics);
    }

    public CompareResult compareVideos(Path first, Path second, AnalysisOptions options) {
        AnalysisOptions opts = options == null ? AnalysisOptions.defaults() : options;
        long start = System.nanoTime();
        long heap = usedHeap();
        List<AnalysisWarning> warnings = new ArrayList<>();
        AnalysisResult analysisA = analyzeVideo(first, opts.withCollectAppearance(true));
        AnalysisResult analysisB = analyzeVideo(second, opts.withCollectAppearance(true));
        warnings.addAll(analysisA.warnings());
        warnings.addAll(analysisB.warnings());
        @SuppressWarnings("unchecked")
        Map<Integer, Appearance.Features> mapA = (Map<Integer, Appearance.Features>)
                analysisA.artifacts().getOrDefault("trackFeatures", Map.of());
        @SuppressWarnings("unchecked")
        Map<Integer, Appearance.Features> mapB = (Map<Integer, Appearance.Features>)
                analysisB.artifacts().getOrDefault("trackFeatures", Map.of());
        List<Integer> idsA = new ArrayList<>(mapA.keySet());
        List<Integer> idsB = new ArrayList<>(mapB.keySet());
        List<Appearance.Features> featuresA = new ArrayList<>();
        for (Integer id : idsA) {
            featuresA.add(mapA.get(id));
        }
        List<Appearance.Features> featuresB = new ArrayList<>();
        for (Integer id : idsB) {
            featuresB.add(mapB.get(id));
        }
        if (featuresA.isEmpty() || featuresB.isEmpty()) {
            warnings.add(AnalysisWarning.of("NO_TRACKS",
                    "one or both videos produced no confirmed tracks"));
        }
        List<com.wgh.visionkit.api.Rect> eventRegions = new ArrayList<>();
        for (TaskEvidence evidence : analysisB.evidence()) {
            if (evidence.kind().startsWith("event-")) {
                ObjectAnalysis.addRegion(eventRegions, evidence.region());
            }
        }
        double threshold = opts.overrides().matchThreshold() != null
                ? opts.overrides().matchThreshold() : ObjectAnalysis.DEFAULT_MATCH_THRESHOLD;
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("capability", "compareVideos");
        params.put("tracksA", featuresA.size());
        params.put("tracksB", featuresB.size());
        params.put("temporalAlignment", false);
        params.put("framesA", analysisA.diagnostics().framesProcessed());
        params.put("framesB", analysisB.diagnostics().framesProcessed());
        AnalyzeResultHolder holder = new AnalyzeResultHolder(analysisA, analysisB);
        AnalysisDiagnostics diagnostics = new AnalysisDiagnostics(
                analysisA.diagnostics().framesDecoded() + analysisB.diagnostics().framesDecoded(),
                analysisA.diagnostics().framesProcessed()
                        + analysisB.diagnostics().framesProcessed(),
                (System.nanoTime() - start) / 1_000_000L, Math.max(0, usedHeap() - heap),
                BackendInfo.pureJava().name(),
                analysisA.diagnostics().cancelled() || analysisB.diagnostics().cancelled(),
                Map.of("eventsA", analysisA.events().size(),
                        "eventsB", analysisB.events().size()));
        CompareResult result = ObjectAnalysis.compare("video-video", featuresA, featuresB,
                idsA, idsB, holder.countsA, holder.countsB, eventRegions, threshold, params,
                warnings, diagnostics);
        Map<String, Object> withTracks = new LinkedHashMap<>(result.paramsUsed());
        withTracks.put("trackMatched", result.matched().size() + result.movedOrDeformed().size());
        withTracks.put("tracksOnlyA", result.onlyA().size());
        withTracks.put("tracksOnlyB", result.onlyB().size());
        return new CompareResult(result.mode(), result.matched(), result.movedOrDeformed(),
                result.onlyA(), result.onlyB(), result.countsA(), result.countsB(),
                result.eventDelta(), result.changeRegions(), withTracks, result.warnings(),
                result.diagnostics());
    }

    /**
     * Frame-index aligned comparison of two videos. Both streams are decoded in
     * lockstep, each with its own background model; a 3x3 grid records where the
     * foreground coverage differs by more than {@code coverageDelta}. Runs of at
     * least three ticks become
     * {@link TemporalCompareResult.RegionChange} entries, so "one more person" and
     * "this region went from occupied to empty" are reported with start/end time.
     * This is region/count alignment, not per-object identity tracking.
     */
    public TemporalCompareResult compareVideosAligned(Path first, Path second,
                                                      AnalysisOptions options) {
        AnalysisOptions opts = options == null ? AnalysisOptions.defaults() : options;
        long start = System.nanoTime();
        long heap = usedHeap();
        List<AnalysisWarning> warnings = new ArrayList<>();
        List<TemporalCompareResult.RegionChange> changes = new ArrayList<>();
        int grid = 3;
        int minRunTicks = 3;
        double coverageDelta = 0.02;
        float learningRate = 0.01f;
        int ticks = 0;
        int peakA = 0;
        int peakB = 0;
        long sumA = 0;
        long sumB = 0;
        boolean cancelled = false;
        boolean budget = false;
        long fpsA = 0;
        long fpsB = 0;
        int frameWidth = 0;
        int frameHeight = 0;

        VideoSourceConfig sourceConfig = new VideoSourceConfig(opts.maxFrames(),
                opts.sampleRate(), () -> opts.cancellationToken().isCancelled());
        try (VideoFrameSequence sequenceA = MediaInputs.openVideo(first, sourceConfig);
             VideoFrameSequence sequenceB = MediaInputs.openVideo(second, sourceConfig)) {
            fpsA = Math.round(sequenceA.meta().fps() * 1000);
            fpsB = Math.round(sequenceB.meta().fps() * 1000);
            if (fpsA > 0 && fpsB > 0 && Math.abs(fpsA - fpsB) > 0.05 * Math.max(fpsA, fpsB)) {
                warnings.add(AnalysisWarning.of("FPS_MISMATCH",
                        "frame-index alignment assumes equal frame rates; A="
                                + sequenceA.meta().fps() + ", B=" + sequenceB.meta().fps()));
            }
            com.wgh.visionkit.segmentation.Mog2ForegroundSegmenter segmenterA = null;
            com.wgh.visionkit.segmentation.Mog2ForegroundSegmenter segmenterB = null;
            int[] runKind = new int[grid * grid];
            int[] runStart = new int[grid * grid];
            int[] runEnd = new int[grid * grid];
            long[] runStartNanos = new long[grid * grid];
            long[] runEndNanos = new long[grid * grid];
            int[] runCountA = new int[grid * grid];
            int[] runCountB = new int[grid * grid];
            double[] runCoverageA = new double[grid * grid];
            double[] runCoverageB = new double[grid * grid];
            java.util.Arrays.fill(runStart, -1);
            try {
                while (true) {
                    if (opts.cancellationToken().isCancelled()) {
                        cancelled = true;
                        break;
                    }
                    if (ticks >= opts.maxFrames()) {
                        long totalA = sequenceA.meta().totalFrames();
                        long totalB = sequenceB.meta().totalFrames();
                        long emittableA = totalA <= 0 ? -1
                                : (totalA + opts.sampleRate() - 1) / opts.sampleRate();
                        long emittableB = totalB <= 0 ? -1
                                : (totalB + opts.sampleRate() - 1) / opts.sampleRate();
                        budget = !(emittableA > 0 && emittableB > 0
                                && ticks >= Math.min(emittableA, emittableB));
                        break;
                    }
                    if (!sequenceA.next() || !sequenceB.next()) {
                        break;
                    }
                    ImageFrame frameA = sequenceA.current();
                    ImageFrame frameB = sequenceB.current();
                    if (frameA.width() != frameB.width()
                            || frameA.height() != frameB.height()) {
                        throw new com.wgh.visionkit.api.InvalidImageException(
                                "videos have different frame sizes",
                                Map.of("widthA", frameA.width(), "heightA", frameA.height(),
                                        "widthB", frameB.width(), "heightB", frameB.height()));
                    }
                    if (segmenterA == null) {
                        int minArea = Math.max(8,
                                (int) Math.round(frameA.width() * frameA.height() * 1e-5));
                        com.wgh.visionkit.segmentation.Mog2Config config =
                                new com.wgh.visionkit.segmentation.Mog2Config(
                                        500, 16f, true, learningRate, minArea, 0, false);
                        segmenterA = new com.wgh.visionkit.segmentation.Mog2ForegroundSegmenter(
                                config);
                        segmenterB = new com.wgh.visionkit.segmentation.Mog2ForegroundSegmenter(
                                config);
                    }
                    com.wgh.visionkit.segmentation.SegmentationResult segA =
                            segmenterA.update(frameA);
                    com.wgh.visionkit.segmentation.SegmentationResult segB =
                            segmenterB.update(frameB);
                    peakA = Math.max(peakA, segA.blobs().size());
                    peakB = Math.max(peakB, segB.blobs().size());
                    sumA += segA.blobs().size();
                    sumB += segB.blobs().size();

                    int width = frameA.width();
                    int height = frameA.height();
                    frameWidth = width;
                    frameHeight = height;
                    for (int gy = 0; gy < grid; gy++) {
                        for (int gx = 0; gx < grid; gx++) {
                            int x1 = width * gx / grid;
                            int x2 = width * (gx + 1) / grid;
                            int y1 = height * gy / grid;
                            int y2 = height * (gy + 1) / grid;
                            int index = gy * grid + gx;
                            int countA = countBlobs(segA, x1, y1, x2, y2);
                            int countB = countBlobs(segB, x1, y1, x2, y2);
                            double coverageA = coverage(segA, x1, y1, x2, y2);
                            double coverageB = coverage(segB, x1, y1, x2, y2);
                            double delta = coverageB - coverageA;
                            int kind = delta > coverageDelta ? 1
                                    : (delta < -coverageDelta ? -1 : 0);
                            if (kind != runKind[index]) {
                                closeRun(changes, index, runKind[index], runStart[index],
                                        runEnd[index], runStartNanos[index], runEndNanos[index],
                                        runCountA[index], runCountB[index],
                                        runCoverageA[index], runCoverageB[index], minRunTicks,
                                        width, height, grid);
                                runKind[index] = kind;
                                runStart[index] = ticks;
                                runStartNanos[index] = frameA.timestampNanos();
                                runCountA[index] = countA;
                                runCountB[index] = countB;
                                runCoverageA[index] = coverageA;
                                runCoverageB[index] = coverageB;
                            }
                            runEnd[index] = ticks;
                            runEndNanos[index] = frameA.timestampNanos();
                            runCountA[index] = countA;
                            runCountB[index] = countB;
                            runCoverageA[index] = coverageA;
                            runCoverageB[index] = coverageB;
                        }
                    }
                    ticks++;
                }
                for (int i = 0; i < runKind.length; i++) {
                    closeRun(changes, i, runKind[i], runStart[i], runEnd[i],
                            runStartNanos[i], runEndNanos[i], runCountA[i], runCountB[i],
                            runCoverageA[i], runCoverageB[i], minRunTicks, frameWidth,
                            frameHeight, grid);
                }
            } finally {
                if (segmenterA != null) {
                    segmenterA.close();
                    segmenterB.close();
                }
            }
        }
        if (cancelled) {
            warnings.add(AnalysisWarning.of("CANCELLED",
                    "comparison stopped by the cancellation token"));
        } else if (budget) {
            warnings.add(AnalysisWarning.of("FRAME_BUDGET",
                    "comparison stopped at maxFrames=" + opts.maxFrames()));
        }
        if (ticks == 0) {
            warnings.add(AnalysisWarning.of("NO_FRAMES", "no aligned frame pair was decoded"));
        }
        int added = 0;
        int removed = 0;
        for (TemporalCompareResult.RegionChange change : changes) {
            if (change.kind().equals("ADDED")) {
                added++;
            } else {
                removed++;
            }
        }
        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("peakObjectsA", peakA);
        counts.put("peakObjectsB", peakB);
        counts.put("peakDelta", peakB - peakA);
        counts.put("meanObjectsA", ticks == 0 ? 0.0 : sumA / (double) ticks);
        counts.put("meanObjectsB", ticks == 0 ? 0.0 : sumB / (double) ticks);
        counts.put("addedRegions", added);
        counts.put("removedRegions", removed);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("capability", "compareVideosAligned");
        params.put("grid", grid);
        params.put("minRunTicks", minRunTicks);
        params.put("sampleRate", opts.sampleRate());
        params.put("maxFrames", opts.maxFrames());
        params.put("coverageDelta", coverageDelta);
        params.put("learningRate", learningRate);
        params.put("fpsA", fpsA / 1000.0);
        params.put("fpsB", fpsB / 1000.0);
        AnalysisDiagnostics diagnostics = new AnalysisDiagnostics(ticks, ticks,
                (System.nanoTime() - start) / 1_000_000L, Math.max(0, usedHeap() - heap),
                BackendInfo.pureJava().name(), cancelled,
                Map.of("changes", changes.size(), "ticks", ticks));
        return new TemporalCompareResult("video-video-aligned", ticks, changes, counts, params,
                warnings, diagnostics,
                "Frame-index aligned; equal fps assumed; 3x3 cells; per-tick foreground "
                        + "coverage difference, not identities; static objects are absorbed "
                        + "into the background model (slower learning keeps new ones visible "
                        + "longer); objects that never move in either clip are invisible.");
    }

    private static int countBlobs(com.wgh.visionkit.segmentation.SegmentationResult segmentation,
                                  int x1, int y1, int x2, int y2) {
        int count = 0;
        for (com.wgh.visionkit.segmentation.Blob blob : segmentation.blobs()) {
            com.wgh.visionkit.api.Point2D center = blob.bbox().center();
            if (center.x() >= x1 && center.x() < x2 && center.y() >= y1 && center.y() < y2) {
                count++;
            }
        }
        return count;
    }

    private static double coverage(com.wgh.visionkit.segmentation.SegmentationResult segmentation,
                                   int x1, int y1, int x2, int y2) {
        int total = Math.max(1, (x2 - x1) * (y2 - y1));
        int foreground = 0;
        for (int y = y1; y < y2; y++) {
            for (int x = x1; x < x2; x++) {
                if (segmentation.foreground().get(x, y)) {
                    foreground++;
                }
            }
        }
        return foreground / (double) total;
    }

    private static void closeRun(List<TemporalCompareResult.RegionChange> changes, int index,
                                 int kind, int startTick, int endTick, long startNanos,
                                 long endNanos, int countA, int countB, double coverageA,
                                 double coverageB, int minRunTicks, int width, int height,
                                 int grid) {
        if (kind == 0 || startTick < 0 || endTick - startTick + 1 < minRunTicks) {
            return;
        }
        int cellX = index % grid;
        int cellY = index / grid;
        com.wgh.visionkit.api.Rect region = new com.wgh.visionkit.api.Rect(
                width * cellX / grid, height * cellY / grid,
                width * (cellX + 1) / grid, height * (cellY + 1) / grid);
        changes.add(new TemporalCompareResult.RegionChange(kind > 0 ? "ADDED" : "REMOVED",
                cellX, cellY, region, startTick, endTick, startNanos, endNanos,
                countA, countB, coverageA, coverageB));
    }

    // -------------------------------------------------------------- internals

    private ReIdResult reidentifyImageFrame(ImageFrame frame, AnalysisOptions options,
                                            String kind, long start, long heap) {
        List<AnalysisWarning> warnings = new ArrayList<>();
        ImageFrame gray = ImageOps.gray(frame);
        ParamDeriver.Params params = ParamDeriver.derive(gray, 0, options.overrides(), warnings);
        List<Appearance.Features> features = ObjectAnalysis.fromImage(frame, params, warnings,
                "image");
        double threshold = options.overrides().clusterThreshold() != null
                ? options.overrides().clusterThreshold()
                : ObjectAnalysis.DEFAULT_CLUSTER_THRESHOLD;
        Map<String, Object> paramsUsed = new LinkedHashMap<>(params.asMap());
        paramsUsed.put("capability", "reidentifyImage");
        AnalysisDiagnostics diagnostics = new AnalysisDiagnostics(1, 1,
                (System.nanoTime() - start) / 1_000_000L, Math.max(0, usedHeap() - heap),
                BackendInfo.pureJava().name(), false,
                Map.of("objects", features.size()));
        return ObjectAnalysis.group(kind, features,
                ObjectAnalysis.identityIds(features.size()), threshold, paramsUsed, warnings,
                diagnostics);
    }

    private ReIdResult reidentifyFromAnalysis(AnalysisResult analysis, AnalysisOptions options,
                                              long start, long heap) {
        List<AnalysisWarning> warnings = new ArrayList<>(analysis.warnings());
        @SuppressWarnings("unchecked")
        Map<Integer, Appearance.Features> map = (Map<Integer, Appearance.Features>)
                analysis.artifacts().getOrDefault("trackFeatures", Map.of());
        List<Integer> ids = new ArrayList<>(map.keySet());
        List<Appearance.Features> features = new ArrayList<>();
        for (Integer id : ids) {
            features.add(map.get(id));
        }
        if (features.isEmpty()) {
            warnings.add(AnalysisWarning.of("NO_TRACKS",
                    "no confirmed tracks with appearance samples"));
        }
        double threshold = options.overrides().clusterThreshold() != null
                ? options.overrides().clusterThreshold()
                : ObjectAnalysis.DEFAULT_CLUSTER_THRESHOLD;
        Map<String, Object> paramsUsed = new LinkedHashMap<>(analysis.paramsUsed());
        paramsUsed.put("capability", "reidentifyVideo");
        AnalysisDiagnostics diagnostics = new AnalysisDiagnostics(
                analysis.diagnostics().framesDecoded(), analysis.diagnostics().framesProcessed(),
                (System.nanoTime() - start) / 1_000_000L, Math.max(0, usedHeap() - heap),
                analysis.diagnostics().backend(), analysis.diagnostics().cancelled(),
                Map.of("tracks", features.size()));
        return ObjectAnalysis.group("video-reid", features, ids, threshold, paramsUsed,
                warnings, diagnostics);
    }

    private AnalysisResult analyzePdf(Path file, AnalysisOptions options, long start, long heap) {
        try (PdfDocumentSource pdf = MediaInputs.openPdf(file)) {
            return analyzePdfDocument(pdf, options, start, heap);
        }
    }

    private AnalysisResult analyzePdfDocument(PdfDocumentSource pdf, AnalysisOptions options,
                                              long start, long heap) {
        List<AnalysisWarning> warnings = new ArrayList<>();
        List<Event> events = new ArrayList<>();
        List<TaskEvidence> evidence = new ArrayList<>();
        List<PageLayout> pages = new ArrayList<>();
        List<LayoutWarning> layoutWarnings = new ArrayList<>();
        Map<String, Object> paramsUsed = new LinkedHashMap<>();
        int count = Math.min(pdf.pageCount(), options.maxFrames());
        for (int page = 0; page < count; page++) {
            LayoutInput layoutInput = pdf.layoutInput(page);
            ImageFrame rendered = pdf.renderPage(page, options.pdfDpi());
            AnalysisResult pageResult = ImagePipeline.analyze(rendered, layoutInput, "pdf", false,
                    options, System.nanoTime(), heap);
            for (Event event : pageResult.events()) {
                events.add(rename(event, "P" + page + "-"));
            }
            evidence.addAll(pageResult.evidence());
            warnings.addAll(pageResult.warnings());
            if (paramsUsed.isEmpty()) {
                paramsUsed.putAll(pageResult.paramsUsed());
            }
            LayoutResult layout = pageResult.artifact("layout", LayoutResult.class);
            if (layout != null) {
                for (PageLayout pageLayout : layout.pages()) {
                    pages.add(new PageLayout(pages.size(), pageLayout.regions(),
                            pageLayout.readingOrder(), pageLayout.tables()));
                }
                layoutWarnings.addAll(layout.warnings());
            }
        }
        if (pdf.pageCount() > count) {
            warnings.add(AnalysisWarning.of("PAGE_BUDGET",
                    "only " + count + " of " + pdf.pageCount()
                            + " pages were analysed (maxFrames)"));
        }
        paramsUsed.put("capability", "analyzeImage");
        paramsUsed.put("pdfDpi", options.pdfDpi());
        paramsUsed.put("pages", count);
        LayoutResult combined = new LayoutResult(pages, layoutWarnings);
        Map<String, Object> artifacts = new LinkedHashMap<>();
        artifacts.put("layout", combined);
        long elapsed = (System.nanoTime() - start) / 1_000_000L;
        AnalysisDiagnostics diagnostics = new AnalysisDiagnostics(count, count, elapsed,
                Math.max(0, usedHeap() - heap), BackendInfo.pureJava().name(), false,
                Map.of("pages", count, "events", events.size(),
                        "layoutRegions", pages.stream().mapToInt(p -> p.regions().size()).sum()));
        return new AnalysisResult("pdf", events, evidence, paramsUsed, warnings, diagnostics,
                artifacts);
    }

    private static Event rename(Event event, String prefix) {
        return new Event(prefix + event.eventId(), event.type(), event.startFrame(),
                event.endFrame(), event.startTimeNanos(), event.endTimeNanos(),
                event.trackIds(), event.severity(), event.confidence(), event.ruleIds(),
                event.evidence(), event.notes());
    }

    private static long usedHeap() {
        Runtime runtime = Runtime.getRuntime();
        return runtime.totalMemory() - runtime.freeMemory();
    }

    private static final class AnalyzeResultHolder {
        private final Map<String, Integer> countsA;
        private final Map<String, Integer> countsB;

        private AnalyzeResultHolder(AnalysisResult a, AnalysisResult b) {
            countsA = ObjectAnalysis.eventCounts(a.events());
            countsB = ObjectAnalysis.eventCounts(b.events());
        }
    }
}
