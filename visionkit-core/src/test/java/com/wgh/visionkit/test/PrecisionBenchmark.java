package com.wgh.visionkit.test;

import com.wgh.visionkit.anomaly.RpcaConfig;
import com.wgh.visionkit.anomaly.RpcaDetector;
import com.wgh.visionkit.anomaly.RpcaResult;
import com.wgh.visionkit.api.Detection;
import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.LineSegment;
import com.wgh.visionkit.api.LinearAlgebraBackend;
import com.wgh.visionkit.api.Mask;
import com.wgh.visionkit.api.PageSize;
import com.wgh.visionkit.api.PixelFormat;
import com.wgh.visionkit.api.Point2D;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.api.Track;
import com.wgh.visionkit.api.TrackEvent;
import com.wgh.visionkit.api.TrackEventType;
import com.wgh.visionkit.flow.FlowConfig;
import com.wgh.visionkit.flow.FlowField;
import com.wgh.visionkit.flow.LucasKanadeFlow;
import com.wgh.visionkit.image.ConnectedComponents;
import com.wgh.visionkit.image.Morphology;
import com.wgh.visionkit.layout.LayoutAnalyzer;
import com.wgh.visionkit.layout.LayoutConfig;
import com.wgh.visionkit.layout.LayoutInput;
import com.wgh.visionkit.layout.LayoutResult;
import com.wgh.visionkit.layout.ReadingOrderMode;
import com.wgh.visionkit.layout.Table;
import com.wgh.visionkit.layout.TextBlock;
import com.wgh.visionkit.mot.MotConfig;
import com.wgh.visionkit.mot.MotResult;
import com.wgh.visionkit.mot.MotTracker;
import com.wgh.visionkit.segmentation.Blob;
import com.wgh.visionkit.segmentation.Mog2Config;
import com.wgh.visionkit.segmentation.Mog2ForegroundSegmenter;
import com.wgh.visionkit.segmentation.SegmentationResult;

import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Deterministic precision/performance benchmark used to compare the library
 * before and after internal quality work. Every section uses the same synthetic
 * input on every run; numbers are printed as {@code BENCH <section> <key>=<value>}
 * so two runs can be diffed.
 *
 * <p>Run with:
 * {@code java -cp target/classes:target/test-classes com.wgh.visionkit.test.PrecisionBenchmark}</p>
 */
public final class PrecisionBenchmark {

    private PrecisionBenchmark() {
    }

    public static void main(String[] args) {
        Locale.setDefault(Locale.ROOT);
        foregroundPrecision();
        motAssociation();
        rpcaLocalisation();
        layoutGrid();
        flowPrecision();
        performance();
        parallelPerformance();
    }

    // ------------------------------------------------------------------
    // Foreground: anti-aliased disc, known geometry
    // ------------------------------------------------------------------
    private static void foregroundPrecision() {
        int width = 128;
        int height = 128;
        double cx = 63.4;
        double cy = 64.7;
        double radius = 18.0;

        ImageFrame background = grayFrame(width, height, (x, y) -> 50 + (x + y) % 20);
        int[][] coverage = new int[height][width];
        ImageFrame frame = grayFrame(width, height, (x, y) -> {
            double a = coverage(x, y, cx, cy, radius);
            int bg = 50 + (x + y) % 20;
            return (int) Math.round(bg * (1.0 - a) + 220 * a);
        });
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                coverage[y][x] = coverage(x, y, cx, cy, radius) >= 0.5 ? 1 : 0;
            }
        }

        Mog2Config config = new Mog2Config(100, 16f, false, 0.08f, 10, 0, false);
        Mog2ForegroundSegmenter segmenter = new Mog2ForegroundSegmenter(config);
        for (int i = 0; i < 12; i++) {
            segmenter.update(background);
        }
        SegmentationResult result = segmenter.update(frame);
        segmenter.close();

        double trueArea = Math.PI * radius * radius;
        Blob largest = result.blobs().stream()
                .max((a, b) -> Integer.compare(a.area(), b.area())).orElse(null);
        int tp = 0;
        int fp = 0;
        int fn = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                boolean gt = coverage[y][x] != 0;
                boolean det = result.foreground().get(x, y);
                if (gt && det) {
                    tp++;
                } else if (det) {
                    fp++;
                } else if (gt) {
                    fn++;
                }
            }
        }
        double iou = tp / (double) Math.max(1, tp + fp + fn);
        double areaErr = largest == null ? Double.NaN : Math.abs(largest.area() - trueArea);
        double centroidErr = largest == null ? Double.NaN
                : Math.hypot(largest.centroid().x() - cx, largest.centroid().y() - cy);
        double bboxErr = largest == null ? Double.NaN : maxBBoxError(largest.bbox(),
                new Rect((float) (cx - radius), (float) (cy - radius),
                        (float) (cx + radius), (float) (cy + radius)));
        System.out.printf(Locale.ROOT, "BENCH foreground mask_iou=%.4f area_err=%.3f "
                        + "centroid_err=%.3f bbox_err=%.3f true_area=%.1f det_area=%d "
                        + "det_bbox=%s%n",
                iou, areaErr, centroidErr, bboxErr, trueArea, largest == null ? -1 : largest.area(),
                largest == null ? "-" : largest.bbox());

        // Light shadow (85% of background brightness) plus a true object.
        int sw = 96;
        int sh = 96;
        foregroundShadow(sw, sh);
    }

    private static void foregroundShadow(int width, int height) {
        ImageFrame background = grayFrame(width, height, (x, y) -> 120);
        Mog2Config config = new Mog2Config(100, 16f, true, 0.08f, 8, 0, false);
        Mog2ForegroundSegmenter segmenter = new Mog2ForegroundSegmenter(config);
        for (int i = 0; i < 12; i++) {
            segmenter.update(background);
        }
        int shadowPixels = 0;
        int shadowFalsePositive = 0;
        int objectPixels = 0;
        int objectDetected = 0;
        SegmentationResult result = segmenter.update(grayFrame(width, height, (x, y) -> {
            if (x >= 20 && x < 50 && y >= 20 && y < 55) {
                return 102;      // soft shadow
            }
            if (x >= 60 && x < 85 && y >= 20 && y < 45) {
                return 205;      // true object
            }
            return 120;
        }));
        segmenter.close();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                boolean shadow = x >= 20 && x < 50 && y >= 20 && y < 55;
                boolean object = x >= 60 && x < 85 && y >= 20 && y < 45;
                boolean det = result.foreground().get(x, y);
                if (shadow) {
                    shadowPixels++;
                    if (det) {
                        shadowFalsePositive++;
                    }
                }
                if (object) {
                    objectPixels++;
                    if (det) {
                        objectDetected++;
                    }
                }
            }
        }
        System.out.printf(Locale.ROOT, "BENCH foreground.shadow fp_ratio=%.4f recall=%.4f%n",
                shadowFalsePositive / (double) Math.max(1, shadowPixels),
                objectDetected / (double) Math.max(1, objectPixels));
    }

    private static double coverage(int px, int py, double cx, double cy, double radius) {
        int inside = 0;
        int samples = 4;
        for (int sy = 0; sy < samples; sy++) {
            for (int sx = 0; sx < samples; sx++) {
                double x = px + (sx + 0.5) / samples;
                double y = py + (sy + 0.5) / samples;
                if (Math.hypot(x - cx, y - cy) <= radius) {
                    inside++;
                }
            }
        }
        return inside / (double) (samples * samples);
    }

    private static double maxBBoxError(Rect a, Rect b) {
        return Math.max(Math.max(Math.abs(a.x1() - b.x1()), Math.abs(a.y1() - b.y1())),
                Math.max(Math.abs(a.x2() - b.x2()), Math.abs(a.y2() - b.y2())));
    }

    // ------------------------------------------------------------------
    // MOT: fast motion and occlusion
    // ------------------------------------------------------------------
    private static void motAssociation() {
        // Scenario A: fast motion, consecutive boxes barely overlap.
        MotConfig fastConfig = new MotConfig(30, 1, 0.3f, 0.1f, true, false, 256);
        MotTracker fast = new MotTracker(fastConfig);
        Set<Integer> fastIds = new HashSet<>();
        int fastSwitches = 0;
        Integer previousId = null;
        for (int frame = 1; frame <= 50; frame++) {
            double x = 4 + (frame - 1) * 22.0;
            MotResult r = fast.update(frame, frame * 33_000_000L,
                    List.of(new Detection((float) x, 40, (float) x + 24, 64, 0.9f, 1)));
            for (TrackEvent e : r.events()) {
                if (e.type() == TrackEventType.NEW) {
                    fastIds.add(e.trackId());
                }
            }
            Integer id = nearestId(r.tracks(), x + 12, 52);
            if (id != null && previousId != null && !id.equals(previousId)) {
                fastSwitches++;
            }
            previousId = id == null ? previousId : id;
        }
        fast.close();
        System.out.printf(Locale.ROOT,
                "BENCH mot.fast unique_ids=%d id_switches=%d%n", fastIds.size(), fastSwitches);

        // Scenario B: two objects cross; one is occluded for 8 frames.
        MotConfig crossConfig = new MotConfig(30, 1, 0.3f, 0.1f, true, false, 256);
        MotTracker cross = new MotTracker(crossConfig);
        Set<Integer> crossIds = new HashSet<>();
        int reidentified = 0;
        int switchesA = 0;
        int switchesB = 0;
        Integer prevA = null;
        Integer prevB = null;
        for (int frame = 1; frame <= 50; frame++) {
            double ax = 10 + (frame - 1) * 2.0;
            double bx = 110 - (frame - 1) * 2.0;
            List<Detection> detections = new ArrayList<>();
            detections.add(new Detection((float) ax, 40, (float) ax + 24, 64, 0.9f, 1));
            if (frame < 25 || frame > 32) {
                detections.add(new Detection((float) bx, 44, (float) bx + 24, 68, 0.9f, 1));
            }
            MotResult r = cross.update(frame, frame * 33_000_000L, detections);
            for (TrackEvent e : r.events()) {
                if (e.type() == TrackEventType.NEW) {
                    crossIds.add(e.trackId());
                }
                if (e.type() == TrackEventType.REIDENTIFIED) {
                    reidentified++;
                }
            }
            Integer idA = nearestId(r.tracks(), ax + 12, 52);
            Integer idB = nearestId(r.tracks(), bx + 12, 56);
            if (idA != null && prevA != null && !idA.equals(prevA)) {
                switchesA++;
            }
            if (idB != null && prevB != null && !idB.equals(prevB)) {
                switchesB++;
            }
            prevA = idA == null ? prevA : idA;
            prevB = idB == null ? prevB : idB;
        }
        cross.close();
        System.out.printf(Locale.ROOT,
                "BENCH mot.occlusion unique_ids=%d reidentified=%d switchesA=%d switchesB=%d%n",
                crossIds.size(), reidentified, switchesA, switchesB);
    }

    private static Integer nearestId(List<Track> tracks, double x, double y) {
        Integer best = null;
        double bestDistance = 30.0;
        for (Track track : tracks) {
            double distance = Math.hypot(track.bbox().center().x() - x, track.bbox().center().y() - y);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = track.trackId();
            }
        }
        return best;
    }

    // ------------------------------------------------------------------
    // RPCA: thin defect crossing a tile seam
    // ------------------------------------------------------------------
    private static void rpcaLocalisation() {
        int width = 96;
        int height = 96;
        int tileSize = 32;
        boolean[][] gt = new boolean[height][width];
        int[][] defects = {{31, 32, 20, 76}, {63, 64, 15, 70},
                {55, 56, 25, 80}, {83, 84, 18, 72}};
        for (int[] defect : defects) {
            for (int y = defect[2]; y < defect[3]; y++) {
                for (int x = defect[0]; x <= defect[1]; x++) {
                    gt[y][x] = true;
                }
            }
        }
        ImageFrame image = grayFrame(width, height, (x, y) -> {
            int value = 20 + x / 2 + y / 4;
            if (gt[y][x]) {
                value = 240;
            }
            return value;
        });
        RpcaConfig config = new RpcaConfig(tileSize, -1.0, 300, 1e-7, 10.0, 2,
                LinearAlgebraBackend.PURE_JAVA);
        RpcaResult result = new RpcaDetector().detect(image, config);

        boolean[][] gtDilated = dilate(gt, 1);
        boolean[][] detDilated = dilate(toMask(result.defectMask()), 1);
        int truePositives = 0;
        int detected = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (result.defectMask().get(x, y)) {
                    detected++;
                    if (gtDilated[y][x]) {
                        truePositives++;
                    }
                }
            }
        }
        int covered = 0;
        int gtCount = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (gt[y][x]) {
                    gtCount++;
                    if (detDilated[y][x]) {
                        covered++;
                    }
                }
            }
        }
        double precision = detected == 0 ? 1.0 : truePositives / (double) detected;
        double recall = gtCount == 0 ? 1.0 : covered / (double) gtCount;
        double f1 = precision + recall == 0 ? 0.0 : 2 * precision * recall / (precision + recall);
        System.out.printf(Locale.ROOT,
                "BENCH rpca precision=%.4f recall=%.4f f1=%.4f blobs=%d expected_blobs=%d%n",
                precision, recall, f1, result.blobs().size(), defects.length);
    }

    // ------------------------------------------------------------------
    // Layout: 3x3 ruled table with jitter and spurious short rules
    // ------------------------------------------------------------------
    private static void layoutGrid() {
        float[] rows = {10f, 110f, 210f, 310f};
        float[] cols = {10f, 110f, 210f, 310f};
        float[] rowJitter = {1.2f, -0.8f, 0.5f, -1.0f};
        float[] colJitter = {-0.9f, 1.1f, -0.4f, 0.8f};
        List<LineSegment> rules = new ArrayList<>();
        for (int i = 0; i < rows.length; i++) {
            float y = rows[i] + rowJitter[i];
            rules.add(new LineSegment(new Point2D(cols[0], y), new Point2D(cols[3], y), 1f));
        }
        for (int i = 0; i < cols.length; i++) {
            float x = cols[i] + colJitter[i];
            rules.add(new LineSegment(new Point2D(x, rows[0]), new Point2D(x, rows[3]), 1f));
        }
        // spurious short rules that do not span the grid
        rules.add(new LineSegment(new Point2D(120, 60), new Point2D(140, 60), 1f));
        rules.add(new LineSegment(new Point2D(260, 140), new Point2D(260, 160), 1f));

        List<TextBlock> blocks = new ArrayList<>();
        String[] labels = {"a", "b", "c", "d", "e", "f", "g", "h", "i"};
        int index = 0;
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 3; c++) {
                float x = cols[c] + 20;
                float y = rows[r] + 30;
                blocks.add(new TextBlock(labels[index++], new Rect(x, y, x + 40, y + 30), 10f, 1f));
            }
        }
        LayoutInput input = new LayoutInput(new PageSize(400, 400), blocks, rules, List.of());
        LayoutResult result = new LayoutAnalyzer().analyze(input,
                new LayoutConfig(1f, 8f, ReadingOrderMode.XY_CUT, true, 100));
        Table table = result.pages().get(0).tables().isEmpty()
                ? null : result.pages().get(0).tables().get(0);
        int cellsWithText = table == null ? 0
                : (int) table.cells().stream().filter(c -> !c.text().isBlank()).count();
        System.out.printf(Locale.ROOT,
                "BENCH layout tables=%d rows=%d cols=%d cells=%d text_cells=%d%n",
                result.pages().get(0).tables().size(),
                table == null ? -1 : table.rows(),
                table == null ? -1 : table.cols(),
                table == null ? 0 : table.cells().size(),
                cellsWithText);
    }

    // ------------------------------------------------------------------
    // Optical flow: sub-pixel translation
    // ------------------------------------------------------------------
    private static void flowPrecision() {
        int width = 96;
        int height = 96;
        double[] source = new double[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                source[y * width + x] = 128 + 60 * Math.sin(0.15 * x + 0.4)
                        * Math.cos(0.11 * y + 0.2) + 30 * Math.sin(0.05 * (x + y));
            }
        }
        double shiftX = 1.6;
        double shiftY = -0.7;
        ImageFrame previous = grayFrameFrom(width, height,
                (x, y) -> (int) Math.round(source[y * width + x]));
        ImageFrame current = grayFrameFrom(width, height,
                (x, y) -> (int) Math.round(bilinear(source, width, height, x - shiftX, y - shiftY)));

        List<Point2D> points = new ArrayList<>();
        for (int gy = 0; gy < 5; gy++) {
            for (int gx = 0; gx < 5; gx++) {
                points.add(new Point2D(20 + gx * 14, 20 + gy * 14));
            }
        }
        FlowField field = new LucasKanadeFlow().estimate(previous, current, points,
                new FlowConfig(3, 15, 20, 1e-5));
        double sum = 0.0;
        double max = 0.0;
        int counted = 0;
        for (Point2D point : points) {
            int px = Math.round(point.x());
            int py = Math.round(point.y());
            double ex = field.dxAt(px, py) - shiftX;
            double ey = field.dyAt(px, py) - shiftY;
            double epe = Math.hypot(ex, ey);
            sum += epe;
            max = Math.max(max, epe);
            counted++;
        }
        System.out.printf(Locale.ROOT, "BENCH flow epe_mean=%.4f epe_max=%.4f points=%d%n",
                sum / counted, max, counted);

        ImageFrame flat = grayFrame(width, height, (x, y) -> 100);
        com.wgh.visionkit.flow.FlowEstimation detailed = new LucasKanadeFlow()
                .estimateDetailed(flat, flat, List.of(new Point2D(48, 48)),
                        new FlowConfig(3, 15, 20, 1e-5));
        System.out.printf(Locale.ROOT, "BENCH flow.flat status=%s magnitude=%.4f%n",
                detailed.status().get(0),
                Math.hypot(detailed.field().dxAt(48, 48), detailed.field().dyAt(48, 48)));
    }

    // ------------------------------------------------------------------
    // Performance and allocation
    // ------------------------------------------------------------------
    private static void performance() {
        com.sun.management.ThreadMXBean bean =
                (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long threadId = Thread.currentThread().getId();

        // Foreground pipeline 640x480
        int fw = 640;
        int fh = 480;
        ImageFrame bg = grayFrame(fw, fh, (x, y) -> 60 + (x + y) % 15);
        ImageFrame fg = grayFrame(fw, fh,
                (x, y) -> x >= 200 && x < 360 && y >= 150 && y < 330 ? 210 : 60 + (x + y) % 15);
        Mog2ForegroundSegmenter segmenter = new Mog2ForegroundSegmenter(
                new Mog2Config(100, 16f, true, 0.05f, 20, 0, false));
        for (int i = 0; i < 15; i++) {
            segmenter.update(bg);
        }
        long a0 = bean.getThreadAllocatedBytes(threadId);
        long t0 = System.nanoTime();
        int frames = 20;
        for (int i = 0; i < frames; i++) {
            segmenter.update(fg);
        }
        long t1 = System.nanoTime();
        long a1 = bean.getThreadAllocatedBytes(threadId);
        segmenter.close();
        System.out.printf(Locale.ROOT, "BENCH perf.foreground ms_per_frame=%.3f "
                        + "mb_per_frame=%.3f%n",
                (t1 - t0) / 1e6 / frames, (a1 - a0) / 1024.0 / 1024.0 / frames);

        // Morphology on 800x600
        Mask mask = new Mask(800, 600);
        java.util.Random random = new java.util.Random(7);
        for (int y = 0; y < 600; y++) {
            for (int x = 0; x < 800; x++) {
                mask.set(x, y, random.nextDouble() < 0.45);
            }
        }
        int morphologyRuns = 6;
        Mask sink = null;
        for (int i = 0; i < 2; i++) {
            sink = Morphology.open(mask, 3);
        }
        a0 = bean.getThreadAllocatedBytes(threadId);
        t0 = System.nanoTime();
        for (int i = 0; i < morphologyRuns; i++) {
            sink = Morphology.open(mask, 3);
        }
        t1 = System.nanoTime();
        a1 = bean.getThreadAllocatedBytes(threadId);
        System.out.printf(Locale.ROOT, "BENCH perf.morphology ms_per_op=%.3f mb_per_op=%.3f "
                        + "sink=%d%n",
                (t1 - t0) / 1e6 / morphologyRuns,
                (a1 - a0) / 1024.0 / 1024.0 / morphologyRuns, sink.count());

        // Connected components
        Mask blobs = new Mask(800, 600);
        for (int b = 0; b < 40; b++) {
            int bx = 20 + (b % 8) * 95;
            int by = 20 + (b / 8) * 110;
            for (int y = by; y < by + 50; y++) {
                for (int x = bx; x < bx + 50; x++) {
                    blobs.set(x, y, true);
                }
            }
        }
        int ccRuns = 20;
        for (int i = 0; i < 3; i++) {
            ConnectedComponents.label(blobs, 5, 1000);
        }
        a0 = bean.getThreadAllocatedBytes(threadId);
        t0 = System.nanoTime();
        int labeled = 0;
        for (int i = 0; i < ccRuns; i++) {
            labeled = ConnectedComponents.label(blobs, 5, 1000).size();
        }
        t1 = System.nanoTime();
        a1 = bean.getThreadAllocatedBytes(threadId);
        System.out.printf(Locale.ROOT, "BENCH perf.components ms_per_op=%.3f mb_per_op=%.3f "
                        + "blobs=%d%n",
                (t1 - t0) / 1e6 / ccRuns,
                (a1 - a0) / 1024.0 / 1024.0 / ccRuns, labeled);

        // RPCA 128x128
        ImageFrame rpcaImage = grayFrame(128, 128, (x, y) ->
                (x >= 60 && x < 66 && y >= 40 && y < 90) ? 220 : 30 + x / 3 + y / 5);
        RpcaConfig rpcaConfig = new RpcaConfig(32, -1.0, 120, 1e-6, 10.0, 4,
                LinearAlgebraBackend.PURE_JAVA);
        RpcaDetector detector = new RpcaDetector();
        detector.detect(rpcaImage, rpcaConfig);
        int rpcaRuns = 3;
        a0 = bean.getThreadAllocatedBytes(threadId);
        t0 = System.nanoTime();
        for (int i = 0; i < rpcaRuns; i++) {
            detector.detect(rpcaImage, rpcaConfig);
        }
        t1 = System.nanoTime();
        a1 = bean.getThreadAllocatedBytes(threadId);
        System.out.printf(Locale.ROOT, "BENCH perf.rpca ms_per_op=%.3f mb_per_op=%.3f%n",
                (t1 - t0) / 1e6 / rpcaRuns, (a1 - a0) / 1024.0 / 1024.0 / rpcaRuns);

        // Optical flow 320x240, 100 points
        int ow = 320;
        int oh = 240;
        ImageFrame o1 = grayFrame(ow, oh, (x, y) -> (x * 7 + y * 13) % 255);
        ImageFrame o2 = grayFrame(ow, oh, (x, y) -> ((x - 2) * 7 + (y + 1) * 13) % 255);
        List<Point2D> flowPoints = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            flowPoints.add(new Point2D(20 + (i % 10) * 28, 20 + (i / 10) * 20));
        }
        LucasKanadeFlow flow = new LucasKanadeFlow();
        FlowConfig flowConfig = new FlowConfig(3, 15, 10, 1e-3);
        for (int i = 0; i < 2; i++) {
            flow.estimate(o1, o2, flowPoints, flowConfig);
        }
        int flowRuns = 5;
        a0 = bean.getThreadAllocatedBytes(threadId);
        t0 = System.nanoTime();
        for (int i = 0; i < flowRuns; i++) {
            flow.estimate(o1, o2, flowPoints, flowConfig);
        }
        t1 = System.nanoTime();
        a1 = bean.getThreadAllocatedBytes(threadId);
        System.out.printf(Locale.ROOT, "BENCH perf.flow ms_per_op=%.3f mb_per_op=%.3f%n",
                (t1 - t0) / 1e6 / flowRuns, (a1 - a0) / 1024.0 / 1024.0 / flowRuns);

        // MOT 100 detections x 200 frames
        MotTracker tracker = new MotTracker(new MotConfig(30, 3, 0.3f, 0.1f, true, false, 512));
        long motFrames = 200;
        a0 = bean.getThreadAllocatedBytes(threadId);
        t0 = System.nanoTime();
        for (int frame = 1; frame <= motFrames; frame++) {
            List<Detection> detections = new ArrayList<>(100);
            for (int i = 0; i < 100; i++) {
                float x = (i % 10) * 60 + (float) Math.sin((frame + i) * 0.1) * 4;
                float y = (i / 10) * 45 + (float) Math.cos((frame + i) * 0.1) * 3;
                detections.add(new Detection(x, y, x + 30, y + 30, 0.9f, 1));
            }
            tracker.update(frame, frame * 33_000_000L, detections);
        }
        t1 = System.nanoTime();
        a1 = bean.getThreadAllocatedBytes(threadId);
        tracker.close();
        System.out.printf(Locale.ROOT, "BENCH perf.mot ms_per_frame=%.3f mb_per_frame=%.3f%n",
                (t1 - t0) / 1e6 / motFrames, (a1 - a0) / 1024.0 / 1024.0 / motFrames);
    }

    // ------------------------------------------------------------------
    // Caller-owned parallelism (the library itself never creates threads)
    // ------------------------------------------------------------------
    private static void parallelPerformance() {
        java.util.concurrent.ExecutorService pool =
                java.util.concurrent.Executors.newFixedThreadPool(4);
        com.wgh.visionkit.api.ParallelOptions options =
                new com.wgh.visionkit.api.ParallelOptions(pool, 4);
        try {
            Mask blobs = new Mask(800, 600);
            for (int b = 0; b < 200; b++) {
                int bx = (b % 20) * 38 + 3;
                int by = (b / 20) * 55 + 3;
                for (int y = by; y < Math.min(600, by + 45); y++) {
                    for (int x = bx; x < Math.min(800, bx + 30); x++) {
                        blobs.set(x, y, true);
                    }
                }
            }
            double serial = timeMs(() -> ConnectedComponents.label(blobs, 5, 1000), 8);
            double parallel = timeMs(() -> ConnectedComponents.label(blobs, 5, 1000, options), 8);
            System.out.printf(Locale.ROOT,
                    "BENCH parallel.components serial_ms=%.3f parallel_ms=%.3f speedup=%.2f%n",
                    serial, parallel, serial / parallel);

            ImageFrame rpcaImage = grayFrame(128, 128, (x, y) ->
                    (x >= 60 && x < 66 && y >= 40 && y < 90) ? 220 : 30 + x / 3 + y / 5);
            RpcaConfig rpcaConfig = new RpcaConfig(32, -1.0, 120, 1e-6, 10.0, 4,
                    LinearAlgebraBackend.PURE_JAVA);
            RpcaDetector detector = new RpcaDetector();
            serial = timeMs(() -> detector.detect(rpcaImage, rpcaConfig), 2);
            parallel = timeMs(() -> detector.detect(rpcaImage, rpcaConfig, options), 2);
            System.out.printf(Locale.ROOT,
                    "BENCH parallel.rpca serial_ms=%.3f parallel_ms=%.3f speedup=%.2f%n",
                    serial, parallel, serial / parallel);

            ImageFrame o1 = grayFrame(320, 240, (x, y) -> (x * 7 + y * 13) % 255);
            ImageFrame o2 = grayFrame(320, 240, (x, y) -> ((x - 2) * 7 + (y + 1) * 13) % 255);
            List<Point2D> points = new ArrayList<>();
            for (int i = 0; i < 100; i++) {
                points.add(new Point2D(20 + (i % 10) * 28, 20 + (i / 10) * 20));
            }
            LucasKanadeFlow flow = new LucasKanadeFlow();
            FlowConfig flowConfig = new FlowConfig(3, 15, 10, 1e-3);
            serial = timeMs(() -> flow.estimate(o1, o2, points, flowConfig), 3);
            parallel = timeMs(() -> flow.estimate(o1, o2, points, flowConfig, options), 3);
            System.out.printf(Locale.ROOT,
                    "BENCH parallel.flow serial_ms=%.3f parallel_ms=%.3f speedup=%.2f%n",
                    serial, parallel, serial / parallel);
        } finally {
            pool.shutdown();
        }
    }

    private static double timeMs(Runnable runnable, int runs) {
        for (int i = 0; i < Math.min(2, runs); i++) {
            runnable.run();
        }
        long start = System.nanoTime();
        for (int i = 0; i < runs; i++) {
            runnable.run();
        }
        return (System.nanoTime() - start) / 1e6 / runs;
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------
    private static double bilinear(double[] source, int width, int height, double x, double y) {
        double cx = Math.max(0, Math.min(width - 1, x));
        double cy = Math.max(0, Math.min(height - 1, y));
        int x0 = (int) Math.floor(cx);
        int y0 = (int) Math.floor(cy);
        int x1 = Math.min(width - 1, x0 + 1);
        int y1 = Math.min(height - 1, y0 + 1);
        double tx = cx - x0;
        double ty = cy - y0;
        double top = source[y0 * width + x0] * (1 - tx) + source[y0 * width + x1] * tx;
        double bottom = source[y1 * width + x0] * (1 - tx) + source[y1 * width + x1] * tx;
        return top * (1 - ty) + bottom * ty;
    }

    private static boolean[][] toMask(Mask mask) {
        boolean[][] out = new boolean[mask.height()][mask.width()];
        for (int y = 0; y < mask.height(); y++) {
            for (int x = 0; x < mask.width(); x++) {
                out[y][x] = mask.get(x, y);
            }
        }
        return out;
    }

    private static boolean[][] dilate(boolean[][] mask, int radius) {
        int h = mask.length;
        int w = mask[0].length;
        boolean[][] out = new boolean[h][w];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (!mask[y][x]) {
                    continue;
                }
                for (int dy = -radius; dy <= radius; dy++) {
                    for (int dx = -radius; dx <= radius; dx++) {
                        int nx = x + dx;
                        int ny = y + dy;
                        if (nx >= 0 && ny >= 0 && nx < w && ny < h) {
                            out[ny][nx] = true;
                        }
                    }
                }
            }
        }
        return out;
    }

    private static ImageFrame grayFrame(int width, int height,
                                        java.util.function.IntBinaryOperator pixel) {
        return grayFrameFrom(width, height, (x, y) -> pixel.applyAsInt(x, y));
    }

    private static ImageFrame grayFrameFrom(int width, int height,
                                            java.util.function.IntBinaryOperator pixel) {
        ByteBuffer buffer = ByteBuffer.allocate(width * height);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                buffer.put(y * width + x,
                        (byte) Math.max(0, Math.min(255, pixel.applyAsInt(x, y))));
            }
        }
        return ImageFrame.wrap(width, height, width, PixelFormat.GRAY8, buffer, 0, 0);
    }
}
