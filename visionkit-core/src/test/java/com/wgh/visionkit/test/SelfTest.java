package com.wgh.visionkit.test;

import com.wgh.visionkit.anomaly.RpcaConfig;
import com.wgh.visionkit.anomaly.RpcaDetector;
import com.wgh.visionkit.anomaly.RpcaResult;
import com.wgh.visionkit.api.AlgorithmNotConvergedException;
import com.wgh.visionkit.api.BackendPolicy;
import com.wgh.visionkit.api.Detection;
import com.wgh.visionkit.api.ErrorCode;
import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.LineSegment;
import com.wgh.visionkit.api.LinearAlgebraBackend;
import com.wgh.visionkit.api.Mask;
import com.wgh.visionkit.api.PageSize;
import com.wgh.visionkit.api.ParallelOptions;
import com.wgh.visionkit.api.PixelFormat;
import com.wgh.visionkit.api.Point2D;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.api.ResourceLimitException;
import com.wgh.visionkit.api.Track;
import com.wgh.visionkit.api.TrackEvent;
import com.wgh.visionkit.api.TrackEventType;
import com.wgh.visionkit.api.TrackState;
import com.wgh.visionkit.api.VisionException;
import com.wgh.visionkit.flow.FlowConfig;
import com.wgh.visionkit.flow.FlowField;
import com.wgh.visionkit.flow.LucasKanadeFlow;
import com.wgh.visionkit.image.ConnectedComponents;
import com.wgh.visionkit.image.ImageOps;
import com.wgh.visionkit.image.Morphology;
import com.wgh.visionkit.layout.LayoutAnalyzer;
import com.wgh.visionkit.layout.LayoutConfig;
import com.wgh.visionkit.layout.LayoutInput;
import com.wgh.visionkit.layout.LayoutResult;
import com.wgh.visionkit.layout.PageLayout;
import com.wgh.visionkit.layout.ReadingOrderMode;
import com.wgh.visionkit.layout.Region;
import com.wgh.visionkit.layout.RegionType;
import com.wgh.visionkit.layout.Table;
import com.wgh.visionkit.layout.TextBlock;
import com.wgh.visionkit.math.Hungarian;
import com.wgh.visionkit.math.KalmanFilter;
import com.wgh.visionkit.math.PureJavaSvd;
import com.wgh.visionkit.math.Svd;
import com.wgh.visionkit.mot.MotConfig;
import com.wgh.visionkit.mot.MotResult;
import com.wgh.visionkit.mot.MotTracker;
import com.wgh.visionkit.segmentation.Blob;
import com.wgh.visionkit.segmentation.ForegroundSegmenter;
import com.wgh.visionkit.segmentation.Mog2Config;
import com.wgh.visionkit.segmentation.Mog2ForegroundSegmenter;
import com.wgh.visionkit.segmentation.SegmentationResult;
import com.wgh.visionkit.spi.VisionBackends;
import com.wgh.visionkit.temporal.ChangePointConfig;
import com.wgh.visionkit.temporal.ChangePointDetector;
import com.wgh.visionkit.temporal.ChangePointResult;
import com.wgh.visionkit.temporal.CostModel;
import com.wgh.visionkit.temporal.FeatureSeries;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntBinaryOperator;

/**
 * Plain-JDK self checks for the core module. Run with:
 * {@code java -cp target/classes:target/test-classes com.wgh.visionkit.test.SelfTest}.
 */
public final class SelfTest {
    private static int checks;

    private SelfTest() {
    }

    public static void main(String[] args) throws Exception {
        run("api-and-image", SelfTest::apiAndImage);
        run("math", SelfTest::math);
        run("mot", SelfTest::mot);
        run("layout", SelfTest::layout);
        run("foreground", SelfTest::foreground);
        run("change-points", SelfTest::changePoints);
        run("rpca", SelfTest::rpca);
        run("flow", SelfTest::flow);
        run("backends", SelfTest::backends);
        run("concurrency", SelfTest::concurrency);
        run("exceptions", SelfTest::exceptions);
        System.out.println("ALL CORE SELF-CHECKS PASSED (" + checks + " assertions)");
    }

    private static void run(String name, Check check) {
        try {
            check.run();
            System.out.println("[PASS] " + name);
        } catch (Throwable t) {
            System.err.println("[FAIL] " + name);
            t.printStackTrace();
            System.exit(1);
        }
    }

    private interface Check {
        void run() throws Exception;
    }

    private static void apiAndImage() {
        ByteBuffer buffer = ByteBuffer.allocate(4 * 4);
        for (int i = 0; i < buffer.capacity(); i++) {
            buffer.put(i, (byte) i);
        }
        ImageFrame frame = ImageFrame.wrap(4, 4, 4, PixelFormat.GRAY8, buffer, 7, 99);
        check(frame.grayAt(3, 3) == 15, "grayAt");
        check(frame.frameId() == 7 && frame.timestampNanos() == 99, "metadata");
        expectCode(ErrorCode.INVALID_IMAGE, () -> ImageFrame.wrap(4, 4, 2, PixelFormat.GRAY8,
                ByteBuffer.allocate(64), 0, 0));

        Mask mask = new Mask(8, 8);
        mask.set(2, 2, true);
        mask.set(3, 3, true);
        check(mask.count() == 2, "mask count");
        check(mask.boundingBox().equals(new Rect(2, 2, 4, 4)), "mask bbox");
        check(!mask.get(-1, -1), "mask out of bounds reads false");
        expectCode(ErrorCode.INVALID_INPUT, () -> mask.set(9, 9, true));

        ImageFrame rgb = ImageOps.convert(frame, PixelFormat.RGB24);
        check(rgb.format() == PixelFormat.RGB24 && rgb.width() == 4, "convert rgb");
        ImageFrame gray = ImageOps.gray(rgb);
        check(gray.format() == PixelFormat.GRAY8, "convert gray");
        check(ImageOps.roi(frame, new Rect(1, 1, 3, 3)).width() == 2, "roi");
        check(ImageOps.resize(frame, 2, 2, com.wgh.visionkit.api.ResizeMode.BILINEAR).height() == 2,
                "resize");
        ImageFrame copy = ImageOps.copy(frame);
        check(copy.grayAt(1, 1) == frame.grayAt(1, 1), "copy");
        int[] histogram = ImageOps.histogram(frame);
        int histogramTotal = 0;
        for (int bin : histogram) {
            histogramTotal += bin;
        }
        check(histogram.length == 256 && histogramTotal == 16, "histogram");

        Mask line = new Mask(7, 7);
        for (int x = 2; x <= 4; x++) {
            line.set(x, 3, true);
        }
        Mask shape = new Mask(7, 7);
        for (int y = 2; y <= 4; y++) {
            for (int x = 2; x <= 4; x++) {
                shape.set(x, y, true);
            }
        }
        shape.set(0, 0, true);
        check(Morphology.open(shape, 1).count() == 9, "morphology open removes noise");
        check(Morphology.close(Morphology.dilate(line, 1), 1).count() > 0, "morphology close");

        Mask blobs = new Mask(20, 10);
        for (int y = 1; y < 4; y++) {
            for (int x = 1; x < 4; x++) {
                blobs.set(x, y, true);
            }
        }
        for (int y = 5; y < 8; y++) {
            for (int x = 10; x < 15; x++) {
                blobs.set(x, y, true);
            }
        }
        for (int y = 4; y < 8; y++) {
            for (int x = 16; x < 19; x++) {
                blobs.set(x, y, true);
            }
        }
        List<Blob> labeled = ConnectedComponents.label(blobs, 1, 10);
        check(labeled.size() == 3, "connected components");
        check(labeled.get(0).area() == 15, "blob area sorted");
        expectCode(ErrorCode.RESOURCE_LIMIT_EXCEEDED,
                () -> ConnectedComponents.label(blobs, 1, 1));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Blob> parallel = ConnectedComponents.label(blobs, 1, 10,
                    new ParallelOptions(pool, 2));
            check(parallel.size() == labeled.size(), "parallel component count");
            int serialArea = labeled.stream().mapToInt(Blob::area).sum();
            int parallelArea = parallel.stream().mapToInt(Blob::area).sum();
            check(serialArea == parallelArea, "parallel component area");
        } finally {
            pool.shutdownNow();
        }
    }

    private static void math() {
        PureJavaSvd svd = new PureJavaSvd();
        double[][] wide = randomMatrix(5, 8, 11L);
        checkSvdReconstruction(svd, wide, "wide");
        double[][] tall = randomMatrix(8, 5, 12L);
        checkSvdReconstruction(svd, tall, "tall");

        double[][] cost = {{1, 2}, {2, 1}};
        int[] assignment = Hungarian.solve(cost);
        check(assignment[0] == 0 && assignment[1] == 1, "hungarian square");
        double[][] rectangular = {{1, 9, 9}, {9, 1, 9}};
        int[] rectangularAssignment = Hungarian.solve(rectangular);
        check(rectangularAssignment[0] == 0 && rectangularAssignment[1] == 1,
                "hungarian rectangular");

        KalmanFilter kalman = new KalmanFilter(new double[]{0, 0, 10, 10, 0, 0, 0, 0});
        kalman.predict();
        double[] state = kalman.update(new double[]{2, 2, 10, 10});
        check(Math.abs(state[0] - 2) < 5 && Math.abs(state[1] - 2) < 5, "kalman update");
        check(kalman.covariance().length == 8, "kalman covariance");
    }

    private static void checkSvdReconstruction(Svd svd, double[][] matrix, String label) {
        Svd.SvdResult result = svd.decompose(matrix);
        int rows = matrix.length;
        int cols = matrix[0].length;
        double[][] reconstructed = new double[rows][cols];
        for (int i = 0; i < rows; i++) {
            for (int j = 0; j < cols; j++) {
                double sum = 0;
                for (int k = 0; k < result.s().length; k++) {
                    sum += result.u()[i][k] * result.s()[k] * result.vt()[k][j];
                }
                reconstructed[i][j] = sum;
            }
        }
        double error = 0;
        double norm = 0;
        for (int i = 0; i < rows; i++) {
            for (int j = 0; j < cols; j++) {
                error += (reconstructed[i][j] - matrix[i][j]) * (reconstructed[i][j] - matrix[i][j]);
                norm += matrix[i][j] * matrix[i][j];
            }
        }
        check(Math.sqrt(error / Math.max(norm, 1e-12)) < 1e-6, "svd reconstruction " + label);
    }

    private static double[][] randomMatrix(int rows, int cols, long seed) {
        java.util.Random random = new java.util.Random(seed);
        double[][] matrix = new double[rows][cols];
        for (int i = 0; i < rows; i++) {
            for (int j = 0; j < cols; j++) {
                matrix[i][j] = random.nextDouble();
            }
        }
        return matrix;
    }

    private static void mot() {
        MotConfig config = new MotConfig(5, 1, 0.1f, 0.1f, true, false, 10);
        MotTracker tracker = new MotTracker(config);
        boolean sawNew = false;
        boolean sawConfirmed = false;
        int trackId = -1;
        for (int frame = 1; frame <= 10; frame++) {
            int x = 10 + frame * 2;
            MotResult result = tracker.update(frame, frame * 1_000_000L,
                    List.of(new Detection(x, 10, x + 20, 30, 0.9f, 1)));
            check(result.tracks().size() == 1, "mot single track");
            Track track = result.tracks().get(0);
            if (trackId < 0) {
                trackId = track.trackId();
            }
            check(track.trackId() == trackId, "mot identity stable");
            check(track.state() == TrackState.CONFIRMED, "mot confirmed");
            for (TrackEvent event : result.events()) {
                sawNew |= event.type() == TrackEventType.NEW;
                sawConfirmed |= event.type() == TrackEventType.CONFIRMED;
            }
        }
        check(sawNew && sawConfirmed, "mot events");

        int x = 10 + 10 * 2;
        MotResult low = tracker.update(11, 11_000_000L,
                List.of(new Detection(x, 10, x + 20, 30, 0.2f, 1)));
        check(low.tracks().size() == 1, "bytetrack low score keeps track");
        check(low.tracks().get(0).state() == TrackState.CONFIRMED, "bytetrack state");
        check(low.events().stream().noneMatch(e -> e.type() == TrackEventType.LOST),
                "bytetrack no lost event");

        expectCode(ErrorCode.INVALID_INPUT,
                () -> tracker.update(11, 12_000_000L, List.of()));
        tracker.close();
        tracker.close();
        expectCode(ErrorCode.STATE_CLOSED,
                () -> tracker.update(12, 12_000_000L, List.of()));
        expectCode(ErrorCode.STATE_CLOSED, tracker::snapshot);
        expectCode(ErrorCode.STATE_CLOSED, tracker::reset);

        MotTracker crowded = new MotTracker(new MotConfig(5, 1, 0.1f, 0.1f, false, false, 1));
        expectCode(ErrorCode.RESOURCE_LIMIT_EXCEEDED,
                () -> crowded.update(1, 1L, List.of(
                        new Detection(0, 0, 10, 10, 0.9f, 1),
                        new Detection(100, 100, 110, 110, 0.9f, 1))));

        MotTracker ocSort = new MotTracker(new MotConfig(5, 1, 0.1f, 0.1f, false, true, 10));
        for (int frame = 1; frame <= 6; frame++) {
            int px = 10 + frame * 5;
            MotResult result = ocSort.update(frame, frame * 1_000_000L,
                    List.of(new Detection(px, 20, px + 20, 40, 0.95f, 1)));
            check(result.tracks().size() == 1, "ocsort track");
        }
    }

    private static void layout() {
        LayoutAnalyzer analyzer = new LayoutAnalyzer();
        PageSize page = new PageSize(600, 800);
        LayoutInput input = new LayoutInput(page,
                List.of(
                        new TextBlock("Title", new Rect(50, 50, 550, 80), 24f, 1f),
                        new TextBlock("Left paragraph", new Rect(50, 120, 290, 400), 10f, 1f),
                        new TextBlock("Right paragraph", new Rect(310, 120, 550, 400), 10f, 1f),
                        new TextBlock("Footer", new Rect(50, 750, 550, 780), 8f, 1f)),
                List.of(), List.of());
        LayoutConfig config = new LayoutConfig(1f, 8f, ReadingOrderMode.XY_CUT, true, 100);
        LayoutResult result = analyzer.analyze(input, config);
        check(result.pages().size() == 1, "layout pages");
        PageLayout layout = result.pages().get(0);
        check(layout.regions().size() == 4, "layout regions");
        check(layout.readingOrder().size() == 4, "layout reading order");
        check(layout.regions().get(0).type() == RegionType.TITLE, "layout title");
        check(layout.regions().get(1).type() == RegionType.PARAGRAPH, "layout paragraph");
        check(layout.regions().get(3).type() == RegionType.FOOTER, "layout footer");

        for (ReadingOrderMode mode : ReadingOrderMode.values()) {
            LayoutResult modeResult = analyzer.analyze(input,
                    new LayoutConfig(1f, 8f, mode, false, 100));
            check(modeResult.pages().get(0).readingOrder().size() == 4,
                    "layout reading mode " + mode);
        }

        List<TextBlock> cells = List.of(
                new TextBlock("a", new Rect(20, 20, 100, 100), 10f, 1f),
                new TextBlock("b", new Rect(120, 20, 200, 100), 10f, 1f),
                new TextBlock("c", new Rect(20, 120, 100, 200), 10f, 1f),
                new TextBlock("d", new Rect(120, 120, 200, 200), 10f, 1f));
        List<LineSegment> rules = List.of(
                new LineSegment(new Point2D(10, 10), new Point2D(210, 10), 1f),
                new LineSegment(new Point2D(10, 110), new Point2D(210, 110), 1f),
                new LineSegment(new Point2D(10, 210), new Point2D(210, 210), 1f),
                new LineSegment(new Point2D(10, 10), new Point2D(10, 210), 1f),
                new LineSegment(new Point2D(110, 10), new Point2D(110, 210), 1f),
                new LineSegment(new Point2D(210, 10), new Point2D(210, 210), 1f));
        LayoutInput tableInput = new LayoutInput(new PageSize(400, 400), cells, rules, List.of());
        LayoutResult tableResult = analyzer.analyze(tableInput,
                new LayoutConfig(1f, 8f, ReadingOrderMode.XY_CUT, true, 100));
        check(tableResult.pages().get(0).tables().size() == 1, "layout table from rules");
        Table table = tableResult.pages().get(0).tables().get(0);
        check(table.rows() == 2 && table.cols() == 2, "table grid");
        check(table.cells().size() == 4, "table cells");
        check(table.cells().stream().anyMatch(cell -> "a".equals(cell.text())), "table text");

        LayoutInput aligned = new LayoutInput(new PageSize(400, 400), cells, List.of(), List.of());
        LayoutResult alignedResult = analyzer.analyze(aligned,
                new LayoutConfig(1f, 8f, ReadingOrderMode.XY_CUT, true, 100));
        check(alignedResult.pages().get(0).tables().size() == 1, "aligned table heuristic");
        check(alignedResult.warnings().stream().anyMatch(w -> "TABLE_HEURISTIC".equals(w.code())),
                "aligned table warning");

        expectCode(ErrorCode.INSUFFICIENT_DATA, () -> analyzer.analyze(
                new LayoutInput(page, List.of(), List.of(), List.of()), config));
        expectCode(ErrorCode.INVALID_INPUT, () -> analyzer.analyze(
                new LayoutInput(page,
                        List.of(new TextBlock("x", new Rect(0, 0, 700, 20), 10f, 1f)),
                        List.of(), List.of()), config));
        expectCode(ErrorCode.INVALID_INPUT, () -> analyzer.analyze(
                new LayoutInput(page,
                        List.of(new TextBlock("  ", new Rect(10, 10, 100, 30), 10f, 1f)),
                        List.of(), List.of()), config));
        expectCode(ErrorCode.RESOURCE_LIMIT_EXCEEDED, () -> analyzer.analyze(input,
                new LayoutConfig(1f, 8f, ReadingOrderMode.XY_CUT, true, 2)));
    }

    private static void foreground() {
        Mog2Config config = new Mog2Config(100, 16f, false, 0.1f, 5, 0, false);
        ForegroundSegmenter segmenter = new Mog2ForegroundSegmenter(config);
        ImageFrame background = grayFrame(64, 48, (x, y) -> 50);
        for (int frame = 0; frame < 10; frame++) {
            SegmentationResult result = segmenter.update(background);
            check(result.foreground().count() == 0, "background is clean");
            check("pure-java".equals(result.backend().name()), "foreground pure backend");
        }
        ImageFrame withObject = grayFrame(64, 48,
                (x, y) -> x >= 20 && x < 40 && y >= 15 && y < 35 ? 200 : 50);
        SegmentationResult objectResult = segmenter.update(withObject);
        check(objectResult.foreground().count() > 0, "foreground detected");
        check(objectResult.sceneChangeScore() > 0f, "scene change score");
        boolean overlap = objectResult.blobs().stream().anyMatch(blob ->
                blob.bbox().intersection(new Rect(20, 15, 40, 35)).area() > 0);
        check(overlap, "foreground blob overlaps object");

        segmenter.reset();
        check(segmenter.update(background).foreground().count() == 0, "reset reinitialises");
        expectCode(ErrorCode.INVALID_IMAGE, () -> segmenter.update(grayFrame(32, 32, (x, y) -> 0)));
        segmenter.close();
        segmenter.close();
        expectCode(ErrorCode.STATE_CLOSED, () -> segmenter.update(background));
        expectCode(ErrorCode.STATE_CLOSED, segmenter::reset);

        Mog2ForegroundSegmenter refined = new Mog2ForegroundSegmenter(
                new Mog2Config(100, 16f, true, 0.1f, 5, 0, true));
        refined.update(grayFrame(32, 32, (x, y) -> 60));
        SegmentationResult refinedResult = refined.update(grayFrame(32, 32,
                (x, y) -> x >= 10 && x < 20 && y >= 10 && y < 20 ? 180 : 60));
        check(refinedResult.foreground().count() > 0, "grabcut-style refinement");
        refined.close();
    }

    private static void changePoints() {
        int length = 100;
        double[][] values = new double[length][1];
        long[] timestamps = new long[length];
        for (int i = 0; i < length; i++) {
            values[i][0] = i < 50 ? Math.sin(i * 0.3) * 0.1 : 5.0 + Math.sin(i * 0.3) * 0.1;
            timestamps[i] = i * 1_000_000L;
        }
        FeatureSeries series = FeatureSeries.of(values, timestamps);
        ChangePointDetector detector = new ChangePointDetector();
        ChangePointResult result = detector.detect(series,
                new ChangePointConfig(10.0, 5, CostModel.L2, 10));
        check(result.changePoints().size() == 1, "one change point");
        int index = result.changePoints().get(0).index();
        check(index >= 45 && index <= 55, "change point location " + index);
        check(result.segments().size() == 2, "two segments");
        check(result.segments().get(0).startIndex() == 0
                && result.segments().get(1).endIndex() == length, "segments cover series");

        for (CostModel model : new CostModel[]{CostModel.L1, CostModel.RBF}) {
            ChangePointResult modelResult = detector.detect(series,
                    new ChangePointConfig(10.0, 5, model, 10));
            check(!modelResult.segments().isEmpty(), "cost model " + model);
            check(modelResult.segments().get(modelResult.segments().size() - 1).endIndex() == length,
                    "cost model coverage " + model);
        }

        expectCode(ErrorCode.INSUFFICIENT_DATA, () -> detector.detect(
                FeatureSeries.of(new double[][]{{1}, {2}, {3}}, new long[]{0, 1, 2}),
                new ChangePointConfig(1.0, 5, CostModel.L2, 10)));

        double[][] alternating = new double[20][1];
        long[] altTimes = new long[20];
        for (int i = 0; i < 20; i++) {
            alternating[i][0] = i % 2 == 0 ? 0 : 10;
            altTimes[i] = i;
        }
        expectCode(ErrorCode.RESOURCE_LIMIT_EXCEEDED, () -> detector.detect(
                FeatureSeries.of(alternating, altTimes),
                new ChangePointConfig(0.0, 1, CostModel.L2, 1)));
    }

    private static void rpca() {
        int width = 40;
        int height = 40;
        ImageFrame frame = grayFrame(width, height, (x, y) -> {
            int value = 40 + x / 2 + y / 2;
            if (x >= 16 && x < 24 && y >= 16 && y < 24) {
                value = 220;
            }
            return value;
        });
        RpcaConfig config = new RpcaConfig(20, -1.0, 500, 1e-8, 15.0, 5,
                LinearAlgebraBackend.PURE_JAVA);
        RpcaDetector detector = new RpcaDetector();
        RpcaResult result = detector.detect(frame, config);
        check(result.converged(), "rpca converged");
        check(result.defectMask().count() > 0, "rpca defects");
        check(!result.blobs().isEmpty(), "rpca blobs");
        check(result.sparseEnergy() > 0, "rpca sparse energy");
        check(result.iterations() > 0, "rpca iterations");
        check("pure-java".equals(result.backend().name()), "rpca backend");
        boolean overlap = result.blobs().stream().anyMatch(blob ->
                blob.bbox().intersection(new Rect(16, 16, 24, 24)).area() > 0);
        check(overlap, "rpca defect location");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            RpcaResult parallel = detector.detect(frame, config, new ParallelOptions(pool, 2));
            check(parallel.defectMask().count() == result.defectMask().count(),
                    "rpca parallel result");
        } finally {
            pool.shutdownNow();
        }

        expectCode(ErrorCode.INSUFFICIENT_DATA, () -> detector.detect(
                grayFrame(1, 1, (x, y) -> 0), config));
        expectCode(ErrorCode.OPTIONAL_BACKEND_MISSING, () -> detector.detect(frame,
                new RpcaConfig(20, -1.0, 100, 1e-6, 15.0, 5, LinearAlgebraBackend.EJML)));

        RpcaConfig impossible = new RpcaConfig(40, 1e6, 1, 1e-12, 1.0, 1,
                LinearAlgebraBackend.PURE_JAVA);
        try {
            detector.detect(frame, impossible);
            fail("expected ALGORITHM_NOT_CONVERGED");
        } catch (AlgorithmNotConvergedException e) {
            check(e.code() == ErrorCode.ALGORITHM_NOT_CONVERGED, "rpca convergence code");
            check(e.context().get("width").equals(40), "rpca convergence width context");
            check(e.context().containsKey("config"), "rpca convergence config context");
        }
    }

    private static void flow() {
        ImageFrame previous = grayFrame(64, 64, (x, y) -> (x * 3 + y * 5) % 255);
        ImageFrame current = grayFrame(64, 64, (x, y) -> ((x - 2) * 3 + (y - 1) * 5) % 255);
        LucasKanadeFlow flow = new LucasKanadeFlow();
        FlowField field = flow.estimate(previous, current,
                List.of(new Point2D(10, 10)), FlowConfig.defaults());
        check(field.width() == 64 && field.height() == 64, "flow size");
        check(Math.abs(field.dxAt(10, 10) - 2f) < 1.5f, "flow dx " + field.dxAt(10, 10));
        check(Math.abs(field.dyAt(10, 10) - 1f) < 1.5f, "flow dy " + field.dyAt(10, 10));
        expectCode(ErrorCode.INSUFFICIENT_DATA, () -> flow.estimate(previous, current,
                List.of(), FlowConfig.defaults()));
        expectCode(ErrorCode.INVALID_IMAGE, () -> flow.estimate(previous,
                grayFrame(32, 32, (x, y) -> 0), List.of(new Point2D(16, 16)),
                FlowConfig.defaults()));
    }

    private static void backends() {
        check("pure-java".equals(VisionBackends.newLinearAlgebra(BackendPolicy.PURE_JAVA).name()),
                "pure linear algebra");
        check("pure-java".equals(VisionBackends.newLinearAlgebra(BackendPolicy.PREFER_NATIVE).name()),
                "prefer native falls back for linear algebra");
        expectCode(ErrorCode.OPTIONAL_BACKEND_MISSING,
                () -> VisionBackends.newLinearAlgebra(BackendPolicy.REQUIRE_NATIVE));

        Mog2Config config = Mog2Config.defaults();
        ForegroundSegmenter pure = VisionBackends.newForegroundSegmenter(
                BackendPolicy.PURE_JAVA, config);
        check(pure instanceof Mog2ForegroundSegmenter, "pure foreground");
        ForegroundSegmenter fallback = VisionBackends.newForegroundSegmenter(
                BackendPolicy.PREFER_NATIVE, config);
        check(fallback instanceof Mog2ForegroundSegmenter, "prefer native foreground fallback");
        expectCode(ErrorCode.OPTIONAL_BACKEND_MISSING,
                () -> VisionBackends.newForegroundSegmenter(BackendPolicy.REQUIRE_NATIVE, config));
        check(VisionBackends.registry() != null, "registry");
    }

    private static void concurrency() throws Exception {
        LayoutAnalyzer analyzer = new LayoutAnalyzer();
        PageSize page = new PageSize(600, 800);
        LayoutInput input = new LayoutInput(page,
                List.of(
                        new TextBlock("A", new Rect(50, 50, 250, 100), 12f, 1f),
                        new TextBlock("B", new Rect(350, 50, 550, 100), 12f, 1f),
                        new TextBlock("C", new Rect(50, 200, 250, 600), 10f, 1f),
                        new TextBlock("D", new Rect(350, 200, 550, 600), 10f, 1f)),
                List.of(), List.of());
        LayoutConfig config = new LayoutConfig(1f, 8f, ReadingOrderMode.XY_CUT, true, 100);

        ChangePointDetector changePointDetector = new ChangePointDetector();
        double[][] values = new double[40][1];
        long[] timestamps = new long[40];
        for (int i = 0; i < 40; i++) {
            values[i][0] = i < 20 ? 0 : 3;
            timestamps[i] = i;
        }
        FeatureSeries series = FeatureSeries.of(values, timestamps);
        ChangePointConfig changeConfig = new ChangePointConfig(1.0, 3, CostModel.L2, 5);

        RpcaDetector rpcaDetector = new RpcaDetector();
        ImageFrame image = grayFrame(16, 16, (x, y) -> 50);
        RpcaConfig rpcaConfig = new RpcaConfig(8, -1.0, 100, 1e-5, 10.0, 1,
                LinearAlgebraBackend.PURE_JAVA);

        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                futures.add(pool.submit(() -> {
                    check(analyzer.analyze(input, config).pages().size() == 1, "shared layout");
                }));
                futures.add(pool.submit(() -> {
                    check(!changePointDetector.detect(series, changeConfig).segments().isEmpty(),
                            "shared change point");
                }));
                futures.add(pool.submit(() -> {
                    check(rpcaDetector.detect(image, rpcaConfig).converged(),
                            "shared rpca");
                }));
            }
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private static void exceptions() {
        AlgorithmNotConvergedException notConverged =
                new AlgorithmNotConvergedException("test", 10, 0.5);
        check(notConverged.code() == ErrorCode.ALGORITHM_NOT_CONVERGED, "convergence code");
        check(notConverged.retryable(), "convergence retryable");
        check(((Integer) notConverged.context().get("iterations")) == 10, "convergence context");
        VisionException invalid = new com.wgh.visionkit.api.InvalidInputException("test");
        check(!invalid.retryable() && invalid.code() == ErrorCode.INVALID_INPUT,
                "invalid input semantics");
        VisionException missing = new com.wgh.visionkit.api.OptionalBackendMissingException("test");
        check(missing.code() == ErrorCode.OPTIONAL_BACKEND_MISSING && missing.retryable(),
                "missing backend semantics");
        ResourceLimitException limit = new ResourceLimitException("test");
        check(limit.code() == ErrorCode.RESOURCE_LIMIT_EXCEEDED && limit.retryable(),
                "resource limit semantics");
        check(new com.wgh.visionkit.api.InsufficientDataException("test").retryable(),
                "insufficient data retryable");
        check(!new com.wgh.visionkit.api.StateException(ErrorCode.STATE_CLOSED, "test").retryable(),
                "state error not retryable");
    }

    private static ImageFrame grayFrame(int width, int height, IntBinaryOperator pixel) {
        ByteBuffer buffer = ByteBuffer.allocate(width * height);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                buffer.put(y * width + x, (byte) Math.max(0, Math.min(255, pixel.applyAsInt(x, y))));
            }
        }
        return ImageFrame.wrap(width, height, width, PixelFormat.GRAY8, buffer, 0, 0);
    }

    private static void expectCode(ErrorCode expected, Runnable action) {
        try {
            action.run();
            fail("expected " + expected + " but no exception was thrown");
        } catch (VisionException e) {
            check(e.code() == expected, "expected " + expected + " but got " + e.code()
                    + " (" + e.getMessage() + ")");
        }
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void fail(String message) {
        throw new AssertionError(message);
    }
}
