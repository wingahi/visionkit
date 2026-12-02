package com.wgh.visionkit.segmentation;

import com.wgh.visionkit.api.BackendInfo;
import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.InvalidImageException;
import com.wgh.visionkit.api.Mask;
import com.wgh.visionkit.api.StateException;
import com.wgh.visionkit.api.ErrorCode;
import com.wgh.visionkit.image.ConnectedComponents;
import com.wgh.visionkit.image.Morphology;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class Mog2ForegroundSegmenter implements ForegroundSegmenter {
    private final Mog2Config config;
    private BackgroundModel model;
    private boolean closed;

    public Mog2ForegroundSegmenter(Mog2Config config) {
        if (config == null) {
            throw new com.wgh.visionkit.api.InvalidInputException("config is null");
        }
        this.config = config;
    }

    @Override
    public SegmentationResult update(ImageFrame frame) {
        if (closed) {
            throw new StateException(ErrorCode.STATE_CLOSED, "segmenter is closed");
        }
        if (frame == null) {
            throw new InvalidImageException("frame is null");
        }
        if (model != null && (model.width() != frame.width() || model.height() != frame.height())) {
            throw new InvalidImageException("frame size changed from "
                    + model.width() + "x" + model.height(),
                    Map.of("width", frame.width(), "height", frame.height(),
                            "frameId", frame.frameId()));
        }
        if (model == null) {
            model = new BackgroundModel(frame.width(), frame.height());
        }
        BackgroundModel.ForegroundField field = model.apply(frame, config);
        Mask coarse = field.mask();
        if (config.useGrabCutRefinement()) {
            coarse = refineWithColorModels(frame, coarse);
        }
        // No morphological opening/closing here: both move the anti-aliased rim
        // and corrupt the sub-pixel edge fit. Small specks are removed by
        // minBlobArea instead.
        int width = frame.width();
        int height = frame.height();
        int[] labels = ConnectedComponents.labelMap(coarse);
        int components = 0;
        for (int label : labels) {
            components = Math.max(components, label);
        }
        float[] coverage = refineCoverage(frame, labels, components,
                field.backgroundGray(), config.varThreshold());
        Mask foreground = new Mask(width, height);
        double coverageSum = 0.0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                float alpha = coverage[y * width + x];
                coverageSum += alpha;
                if (alpha >= 0.5f) {
                    foreground.set(x, y, true);
                }
            }
        }
        // Geometry is measured over the coverage component (which includes the
        // partially covered rim) so area, centroid and bbox are not biased
        // inward by the 0.5 threshold used for the displayed mask.
        List<PreciseBlob> precise = ConnectedComponents.labelPrecise(labels, width, height,
                coverage, config.minBlobArea(), 10_000);
        List<Blob> blobs = new ArrayList<>(precise.size());
        for (PreciseBlob blob : precise) {
            if (config.maxBlobArea() > 0 && blob.pixelCount() > config.maxBlobArea()) {
                continue;
            }
            blobs.add(new Blob(blob.bbox(), (int) Math.round(blob.area()), blob.centroid()));
        }
        float sceneChange = (float) (coverageSum / (width * (double) height));
        return new SegmentationResult(foreground, blobs, sceneChange, BackendInfo.pureJava());
    }

    /**
     * Turns the binary MOG2 classification into a per-pixel coverage map.
     *
     * <p>The mixture only tells us that a pixel differs from the background; it
     * does not tell us how much of the pixel the object covers. For every
     * connected coarse component we estimate the object's core intensity from
     * strongly-different interior pixels (more than three threshold units), then
     * project each pixel's intensity onto the background-to-core segment. The
     * result is a coverage in {@code [0,1]} whose 0.5 level is an anti-aliased
     * object boundary rather than a binary threshold.</p>
     */
    private static float[] refineCoverage(ImageFrame frame, int[] labels, int components,
                                          float[] backgroundGray, float varThreshold) {
        int width = frame.width();
        int height = frame.height();
        float[] coverage = new float[width * height];
        if (components == 0) {
            return coverage;
        }
        double[] coreSum = new double[components + 1];
        long[] coreCount = new long[components + 1];
        double[] fallbackValue = new double[components + 1];
        double[] fallbackDistance = new double[components + 1];
        double strong = 3.0 * Math.max(1.0, varThreshold);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int index = y * width + x;
                int label = labels[index];
                if (label == 0) {
                    continue;
                }
                int value = frame.grayAt(x, y);
                double distance = Math.abs(value - backgroundGray[index]);
                if (distance > strong) {
                    coreSum[label] += value;
                    coreCount[label]++;
                }
                if (distance > fallbackDistance[label]) {
                    fallbackDistance[label] = distance;
                    fallbackValue[label] = value;
                }
            }
        }
        double[] core = new double[components + 1];
        for (int label = 1; label <= components; label++) {
            core[label] = coreCount[label] > 0
                    ? coreSum[label] / coreCount[label]
                    : fallbackValue[label];
        }
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int index = y * width + x;
                int label = labels[index];
                if (label == 0) {
                    continue;
                }
                int value = frame.grayAt(x, y);
                double background = backgroundGray[index];
                double denominator = core[label] - background;
                double alpha;
                if (Math.abs(denominator) < 2.0) {
                    alpha = 1.0;
                } else {
                    alpha = (value - background) / denominator;
                }
                coverage[index] = (float) Math.max(0.0, Math.min(1.0, alpha));
            }
        }
        return coverage;
    }

    private Mask refineWithColorModels(ImageFrame frame, Mask initial) {
        int bins = 16;
        int[][] fgHist = new int[3][bins];
        int[][] bgHist = new int[3][bins];
        int fgCount = 0;
        int bgCount = 0;
        for (int y = 0; y < frame.height(); y++) {
            for (int x = 0; x < frame.width(); x++) {
                int rgb = frame.rgbAt(x, y);
                int r = (rgb >> 16) & 0xFF;
                int g = (rgb >> 8) & 0xFF;
                int b = rgb & 0xFF;
                if (initial.get(x, y)) {
                    add(fgHist, r, g, b, bins);
                    fgCount++;
                } else {
                    add(bgHist, r, g, b, bins);
                    bgCount++;
                }
            }
        }
        if (fgCount == 0 || bgCount == 0) {
            return initial;
        }
        Mask refined = initial.copy();
        for (int iteration = 0; iteration < 2; iteration++) {
            Mask next = new Mask(frame.width(), frame.height());
            for (int y = 0; y < frame.height(); y++) {
                for (int x = 0; x < frame.width(); x++) {
                    int rgb = frame.rgbAt(x, y);
                    int r = (rgb >> 16) & 0xFF;
                    int g = (rgb >> 8) & 0xFF;
                    int b = rgb & 0xFF;
                    double pfg = probability(fgHist, r, g, b, bins, fgCount);
                    double pbg = probability(bgHist, r, g, b, bins, bgCount);
                    boolean label = pfg > pbg;
                    int votes = 0;
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dx = -1; dx <= 1; dx++) {
                            if (refined.get(x + dx, y + dy)) {
                                votes++;
                            }
                        }
                    }
                    if (votes >= 6) {
                        label = true;
                    } else if (votes <= 3) {
                        label = false;
                    }
                    next.set(x, y, label);
                }
            }
            refined = next;
        }
        return refined;
    }

    private static void add(int[][] hist, int r, int g, int b, int bins) {
        hist[0][r * bins / 256]++;
        hist[1][g * bins / 256]++;
        hist[2][b * bins / 256]++;
    }

    private static double probability(int[][] hist, int r, int g, int b, int bins, int total) {
        int ri = r * bins / 256;
        int gi = g * bins / 256;
        int bi = b * bins / 256;
        double pr = (hist[0][ri] + 1.0) / (total + bins);
        double pg = (hist[1][gi] + 1.0) / (total + bins);
        double pb = (hist[2][bi] + 1.0) / (total + bins);
        return pr * pg * pb;
    }

    @Override
    public void reset() {
        if (closed) {
            throw new StateException(ErrorCode.STATE_CLOSED, "segmenter is closed");
        }
        if (model != null) {
            model.reset();
        }
    }

    @Override
    public void close() {
        closed = true;
        model = null;
    }
}
