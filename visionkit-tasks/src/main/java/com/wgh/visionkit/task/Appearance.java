package com.wgh.visionkit.task;

import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.Rect;

/**
 * Explainable appearance descriptor for candidate re-identification.
 *
 * <p>It is deliberately simple and pure Java: a 3x8 colour histogram, an
 * 8-bin gradient-orientation histogram and two shape ratios. It is extracted
 * from the bounding box only, so background inside the box contaminates the
 * descriptor. This is appearance similarity, not semantic identity.</p>
 */
final class Appearance {
    static final int COLOR_BINS = 8;
    static final int TEXTURE_BINS = 8;

    private Appearance() {
    }

    record Features(String source, long frameId, Rect bbox, float[] color, float[] texture,
                    float aspect, float areaRatio) {
    }

    static Features extract(ImageFrame frame, Rect bbox, String source, long frameId) {
        int x1 = Math.max(0, (int) Math.floor(bbox.x1()));
        int y1 = Math.max(0, (int) Math.floor(bbox.y1()));
        int x2 = Math.min(frame.width(), (int) Math.ceil(bbox.x2()));
        int y2 = Math.min(frame.height(), (int) Math.ceil(bbox.y2()));
        float[] color = new float[COLOR_BINS * 3];
        float[] texture = new float[TEXTURE_BINS];
        if (x2 <= x1 || y2 <= y1) {
            return new Features(source, frameId, bbox, color, texture, 1f,
                    (float) (bbox.area() / (frame.width() * (double) frame.height())));
        }
        int area = (x2 - x1) * (y2 - y1);
        int step = Math.max(1, (int) Math.round(Math.sqrt(area / 4096.0)));
        int samples = 0;
        double magnitudeSum = 0.0;
        for (int y = y1; y < y2; y += step) {
            for (int x = x1; x < x2; x += step) {
                int rgb = frame.rgbAt(x, y);
                int r = (rgb >> 16) & 0xFF;
                int g = (rgb >> 8) & 0xFF;
                int b = rgb & 0xFF;
                color[(r * COLOR_BINS / 256)]++;
                color[COLOR_BINS + (g * COLOR_BINS / 256)]++;
                color[2 * COLOR_BINS + (b * COLOR_BINS / 256)]++;
                if (x > 0 && x < frame.width() - 1 && y > 0 && y < frame.height() - 1) {
                    int gx = frame.grayAt(x + 1, y) - frame.grayAt(x - 1, y);
                    int gy = frame.grayAt(x, y + 1) - frame.grayAt(x, y - 1);
                    double magnitude = Math.hypot(gx, gy);
                    if (magnitude > 8.0) {
                        double angle = Math.atan2(gy, gx);
                        int bin = (int) Math.floor(((angle + Math.PI) / (2 * Math.PI))
                                * TEXTURE_BINS);
                        texture[Math.max(0, Math.min(TEXTURE_BINS - 1, bin))] += magnitude;
                        magnitudeSum += magnitude;
                    }
                }
                samples++;
            }
        }
        normalise(color, samples * 3.0);
        normalise(texture, magnitudeSum);
        float aspect = (float) ((x2 - x1) / (double) Math.max(1, y2 - y1));
        float areaRatio = (float) (area / (frame.width() * (double) frame.height()));
        return new Features(source, frameId, bbox, color, texture, aspect, areaRatio);
    }

    static double colorSimilarity(Features a, Features b) {
        return intersection(a.color, b.color);
    }

    static double textureSimilarity(Features a, Features b) {
        return intersection(a.texture, b.texture);
    }

    static double shapeSimilarity(Features a, Features b) {
        double aspect = ratio(a.aspect, b.aspect);
        double area = ratio(a.areaRatio, b.areaRatio);
        return Math.max(0.0, Math.min(1.0, 0.5 * aspect + 0.5 * area));
    }

    static double overall(Features a, Features b) {
        double value = 0.55 * colorSimilarity(a, b)
                + 0.25 * textureSimilarity(a, b)
                + 0.20 * shapeSimilarity(a, b);
        return Math.max(0.0, Math.min(1.0, value));
    }

    private static double ratio(double a, double b) {
        double max = Math.max(a, b);
        return max <= 1e-9 ? 1.0 : Math.min(a, b) / max;
    }

    private static double intersection(float[] a, float[] b) {
        double sum = 0.0;
        for (int i = 0; i < Math.min(a.length, b.length); i++) {
            sum += Math.min(a[i], b[i]);
        }
        return Math.max(0.0, Math.min(1.0, sum));
    }

    private static void normalise(float[] values, double total) {
        if (total <= 1e-9) {
            return;
        }
        for (int i = 0; i < values.length; i++) {
            values[i] = (float) (values[i] / total);
        }
    }
}
