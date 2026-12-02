package com.wgh.visionkit.flow;

import com.wgh.visionkit.api.ImageFrame;

/**
 * Gray-scale image pyramid (box-filter downsampling) with pre-computed central
 * difference gradients per level. Package-private helper for
 * {@link LucasKanadeFlow}.
 *
 * <p>Computing the gradients once per level removes four of the six bilinear
 * samples that the previous per-iteration solver performed for every window
 * pixel.</p>
 */
final class Pyramid {
    private final double[][] levels;
    private final float[][] gradX;
    private final float[][] gradY;
    private final int[] widths;
    private final int[] heights;
    private final int levelCount;

    Pyramid(ImageFrame frame, int maxLevels, int minSize) {
        int width = frame.width();
        int height = frame.height();
        int levelCountLocal = 1;
        int w = width;
        int h = height;
        while (levelCountLocal < maxLevels && w / 2 >= minSize && h / 2 >= minSize) {
            w /= 2;
            h /= 2;
            levelCountLocal++;
        }
        this.levelCount = levelCountLocal;
        this.widths = new int[levelCountLocal];
        this.heights = new int[levelCountLocal];
        this.levels = new double[levelCountLocal][];
        this.gradX = new float[levelCountLocal][];
        this.gradY = new float[levelCountLocal][];
        widths[0] = width;
        heights[0] = height;
        double[] base = new double[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                base[y * width + x] = frame.grayAt(x, y);
            }
        }
        levels[0] = base;
        for (int l = 1; l < levelCountLocal; l++) {
            int pw = widths[l - 1];
            int ph = heights[l - 1];
            int cw = Math.max(1, pw / 2);
            int ch = Math.max(1, ph / 2);
            widths[l] = cw;
            heights[l] = ch;
            double[] previous = levels[l - 1];
            double[] current = new double[cw * ch];
            for (int y = 0; y < ch; y++) {
                for (int x = 0; x < cw; x++) {
                    int x0 = Math.min(pw - 1, 2 * x);
                    int y0 = Math.min(ph - 1, 2 * y);
                    int x1 = Math.min(pw - 1, 2 * x + 1);
                    int y1 = Math.min(ph - 1, 2 * y + 1);
                    double sum = previous[y0 * pw + x0] + previous[y0 * pw + x1]
                            + previous[y1 * pw + x0] + previous[y1 * pw + x1];
                    current[y * cw + x] = sum * 0.25;
                }
            }
            levels[l] = current;
        }
        for (int l = 0; l < levelCountLocal; l++) {
            computeGradients(l);
        }
    }

    private void computeGradients(int level) {
        int w = widths[level];
        int h = heights[level];
        double[] pixels = levels[level];
        float[] gx = new float[w * h];
        float[] gy = new float[w * h];
        for (int y = 0; y < h; y++) {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                int left = row + Math.max(0, x - 1);
                int right = row + Math.min(w - 1, x + 1);
                int up = Math.max(0, y - 1) * w + x;
                int down = Math.min(h - 1, y + 1) * w + x;
                gx[row + x] = (float) ((pixels[right] - pixels[left]) * 0.5);
                gy[row + x] = (float) ((pixels[down] - pixels[up]) * 0.5);
            }
        }
        gradX[level] = gx;
        gradY[level] = gy;
    }

    int levelCount() {
        return levelCount;
    }

    int width(int level) {
        return widths[level];
    }

    int height(int level) {
        return heights[level];
    }

    double[] pixels(int level) {
        return levels[level];
    }

    /** Bilinear sample of a level with coordinate clamping. */
    double sample(int level, double x, double y) {
        int w = widths[level];
        int h = heights[level];
        double cx = Math.max(0.0, Math.min(w - 1.0, x));
        double cy = Math.max(0.0, Math.min(h - 1.0, y));
        int x0 = (int) Math.floor(cx);
        int y0 = (int) Math.floor(cy);
        int x1 = Math.min(w - 1, x0 + 1);
        int y1 = Math.min(h - 1, y0 + 1);
        double tx = cx - x0;
        double ty = cy - y0;
        double[] p = levels[level];
        double top = p[y0 * w + x0] * (1.0 - tx) + p[y0 * w + x1] * tx;
        double bottom = p[y1 * w + x0] * (1.0 - tx) + p[y1 * w + x1] * tx;
        return top * (1.0 - ty) + bottom * ty;
    }

    double sampleGradientX(int level, double x, double y) {
        return sampleArray(gradX[level], widths[level], heights[level], x, y);
    }

    double sampleGradientY(int level, double x, double y) {
        return sampleArray(gradY[level], widths[level], heights[level], x, y);
    }

    private static double sampleArray(float[] values, int w, int h, double x, double y) {
        double cx = Math.max(0.0, Math.min(w - 1.0, x));
        double cy = Math.max(0.0, Math.min(h - 1.0, y));
        int x0 = (int) Math.floor(cx);
        int y0 = (int) Math.floor(cy);
        int x1 = Math.min(w - 1, x0 + 1);
        int y1 = Math.min(h - 1, y0 + 1);
        double tx = cx - x0;
        double ty = cy - y0;
        double top = values[y0 * w + x0] * (1.0 - tx) + values[y0 * w + x1] * tx;
        double bottom = values[y1 * w + x0] * (1.0 - tx) + values[y1 * w + x1] * tx;
        return top * (1.0 - ty) + bottom * ty;
    }
}
