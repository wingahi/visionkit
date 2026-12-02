package com.wgh.visionkit.segmentation;

import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.Mask;

/**
 * Per-pixel Gaussian mixture background model used by {@link Mog2ForegroundSegmenter}.
 * This is a pure-Java MOG2-style implementation: K components per pixel, online weight
 * update, variance threshold matching and optional shadow suppression.
 *
 * <p>Component matching uses the normalized (Mahalanobis-like) distance rather
 * than raw intensity distance, so a tighter, higher-weight component wins over a
 * loose one. The returned {@link ForegroundField} also carries the per-pixel
 * background intensity and the last observed background colour, which the
 * caller uses for sub-pixel coverage refinement and colour-preserving shadow
 * suppression.</p>
 */
final class BackgroundModel {
    private static final int COMPONENTS = 5;
    private static final double INITIAL_VARIANCE = 225.0;
    private static final double MATCH_SIGMA = 2.5;

    private final int width;
    private final int height;
    private final double[] mean;
    private final double[] variance;
    private final double[] weight;
    /** Last background RGB observed at each pixel, used for shadow tests. */
    private final int[] backgroundColor;
    private boolean initialized;

    BackgroundModel(int width, int height) {
        this.width = width;
        this.height = height;
        int n = width * height * COMPONENTS;
        this.mean = new double[n];
        this.variance = new double[n];
        this.weight = new double[n];
        this.backgroundColor = new int[width * height];
    }

    int width() {
        return width;
    }

    int height() {
        return height;
    }

    record ForegroundField(Mask mask, float[] backgroundGray) {
    }

    ForegroundField apply(ImageFrame frame, Mog2Config config) {
        if (frame.width() != width || frame.height() != height) {
            throw new com.wgh.visionkit.api.InvalidImageException("frame size changed");
        }
        Mask mask = new Mask(width, height);
        float[] backgroundGray = new float[width * height];
        double alpha = config.learningRate();
        double varThreshold = config.varThreshold();

        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int pixel = y * width + x;
                int value = frame.grayAt(x, y);
                int rgb = frame.rgbAt(x, y);
                if (!initialized) {
                    int base = pixel * COMPONENTS;
                    mean[base] = value;
                    variance[base] = INITIAL_VARIANCE;
                    weight[base] = 1.0;
                    backgroundColor[pixel] = rgb;
                    backgroundGray[pixel] = value;
                    mask.set(x, y, false);
                    continue;
                }
                int base = pixel * COMPONENTS;
                int matchedIndex = -1;
                double matchedScore = Double.MAX_VALUE;
                int nearestIndex = -1;
                double nearestRaw = Double.MAX_VALUE;
                for (int k = 0; k < COMPONENTS; k++) {
                    int idx = base + k;
                    if (weight[idx] < 1e-6) {
                        continue;
                    }
                    double diff = value - mean[idx];
                    double dist = diff * diff;
                    if (dist < nearestRaw) {
                        nearestRaw = dist;
                        nearestIndex = idx;
                    }
                    double sigma = Math.sqrt(Math.max(variance[idx], 1e-6));
                    if (Math.abs(diff) <= MATCH_SIGMA * sigma && dist <= varThreshold * varThreshold) {
                        double score = dist / Math.max(variance[idx], 1.0);
                        if (score < matchedScore) {
                            matchedScore = score;
                            matchedIndex = k;
                        }
                    }
                }

                boolean matched = matchedIndex >= 0;
                if (matched) {
                    int idx = base + matchedIndex;
                    double w = weight[idx];
                    weight[idx] = Math.min(1.0, (1.0 - alpha) * w + alpha);
                    double beta = alpha / Math.max(weight[idx], 1e-6);
                    mean[idx] = (1.0 - beta) * mean[idx] + beta * value;
                    double diff = value - mean[idx];
                    variance[idx] = (1.0 - beta) * variance[idx] + beta * diff * diff;
                    variance[idx] = Math.max(variance[idx], 4.0);
                    backgroundColor[pixel] = rgb;
                } else {
                    int weakest = base;
                    for (int k = 1; k < COMPONENTS; k++) {
                        if (weight[base + k] < weight[weakest]) {
                            weakest = base + k;
                        }
                    }
                    mean[weakest] = value;
                    variance[weakest] = INITIAL_VARIANCE;
                    weight[weakest] = alpha;
                }

                double total = 0.0;
                for (int k = 0; k < COMPONENTS; k++) {
                    total += weight[base + k];
                }
                if (total > 0.0) {
                    for (int k = 0; k < COMPONENTS; k++) {
                        weight[base + k] /= total;
                    }
                }

                int reference = matched ? base + matchedIndex
                        : (nearestIndex >= 0 ? nearestIndex : base);
                backgroundGray[pixel] = (float) mean[reference];

                boolean foreground = !matched;
                if (foreground && config.detectShadows()) {
                    foreground = !isShadow(value, rgb, pixel, mean[reference]);
                }
                mask.set(x, y, foreground);
            }
        }
        if (!initialized) {
            initialized = true;
        }
        return new ForegroundField(mask, backgroundGray);
    }

    /**
     * Colour-preserving shadow test. A shadow darkens the pixel but keeps its
     * chromaticity. The previous implementation only looked at the intensity
     * ratio and therefore missed soft shadows brighter than 75% of the
     * background.
     */
    private boolean isShadow(int value, int rgb, int pixel, double backgroundMean) {
        double bgGray = Math.max(backgroundMean, 1.0);
        double ratio = value / bgGray;
        if (ratio < 0.30 || ratio > 0.98 || value >= bgGray) {
            return false;
        }
        int bg = backgroundColor[pixel];
        if (bg == 0) {
            return false;
        }
        int br = (bg >> 16) & 0xFF;
        int bgc = (bg >> 8) & 0xFF;
        int bb = bg & 0xFF;
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        double bgSum = br + bgc + bb + 1e-6;
        double fgSum = r + g + b + 1e-6;
        double chroma = Math.abs(br / bgSum - r / fgSum)
                + Math.abs(bgc / bgSum - g / fgSum)
                + Math.abs(bb / bgSum - b / fgSum);
        return chroma <= 0.12;
    }

    void reset() {
        initialized = false;
        java.util.Arrays.fill(mean, 0.0);
        java.util.Arrays.fill(variance, 0.0);
        java.util.Arrays.fill(weight, 0.0);
        java.util.Arrays.fill(backgroundColor, 0);
    }
}
