package com.wgh.visionkit.test;

import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.PixelFormat;
import com.wgh.visionkit.api.Point2D;
import com.wgh.visionkit.flow.FlowConfig;
import com.wgh.visionkit.flow.FlowEstimation;
import com.wgh.visionkit.flow.FlowStatus;
import com.wgh.visionkit.flow.LucasKanadeFlow;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/** Measures EPE, occlusion flags and border behaviour of the LK flow. */
public final class FlowGapTest {
    private static final double GT_X = 3.4;
    private static final double GT_Y = -2.2;

    public static void main(String[] args) {
        int width = 160;
        int height = 120;
        byte[] first = texture(width, height);
        byte[] shifted = shift(first, width, height, GT_X, GT_Y, -1);
        ImageFrame previous = frame(first, width, height);
        ImageFrame current = frame(shifted, width, height);

        List<Point2D> points = new ArrayList<>();
        for (int y = 12; y < height - 12; y += 20) {
            for (int x = 12; x < width - 12; x += 20) {
                points.add(new Point2D(x, y));
            }
        }
        FlowEstimation result = new LucasKanadeFlow().estimateDetailed(
                previous, current, points, FlowConfig.defaults());
        double epe = 0.0;
        int valid = 0;
        int aperture = 0;
        for (int i = 0; i < points.size(); i++) {
            if (result.status().get(i) != FlowStatus.OK) {
                aperture++;
                continue;
            }
            Point2D point = points.get(i);
            double dx = result.field().dxAt(Math.round(point.x()), Math.round(point.y()));
            double dy = result.field().dyAt(Math.round(point.x()), Math.round(point.y()));
            epe += Math.hypot(dx - GT_X, dy - GT_Y);
            valid++;
        }
        double meanEpe = valid == 0 ? Double.NaN : epe / valid;

        boolean borderRaised = false;
        List<Point2D> border = List.of(new Point2D(2, 2), new Point2D(width - 3, 2),
                new Point2D(2, height - 3), new Point2D(width - 3, height - 3));
        try {
            new LucasKanadeFlow().estimateDetailed(previous, current, border,
                    FlowConfig.defaults());
        } catch (RuntimeException e) {
            borderRaised = true;
        }

        byte[] occluded = shift(first, width, height, GT_X, GT_Y, 60);
        FlowEstimation occludedFlow = new LucasKanadeFlow().estimateDetailed(
                previous, frame(occluded, width, height), points, FlowConfig.defaults());
        int occludedCount = 0;
        for (FlowStatus status : occludedFlow.status()) {
            if (status == FlowStatus.OCCLUDED) {
                occludedCount++;
            }
        }
        byte[] stripes = new byte[width * height];
        byte[] flat = new byte[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                stripes[y * width + x] = (byte) ((x / 8) % 2 == 0 ? 40 : 220);
                flat[y * width + x] = (byte) 128;
            }
        }
        FlowEstimation striped = new LucasKanadeFlow().estimateDetailed(
                frame(stripes, width, height), frame(stripes, width, height), points,
                FlowConfig.defaults());
        int stripeAperture = 0;
        for (FlowStatus status : striped.status()) {
            if (status == FlowStatus.APERTURE) {
                stripeAperture++;
            }
        }
        FlowEstimation flatFlow = new LucasKanadeFlow().estimateDetailed(
                frame(flat, width, height), frame(flat, width, height), points,
                FlowConfig.defaults());
        int flatLowTexture = 0;
        for (FlowStatus status : flatFlow.status()) {
            if (status == FlowStatus.LOW_TEXTURE) {
                flatLowTexture++;
            }
        }
        System.out.printf("FLOW: EPE=%.3fpx ok=%d aperture=%d borderException=%s "
                        + "occludedPoints=%d stripeAperture=%d flatLowTexture=%d%n",
                meanEpe, valid, aperture, borderRaised, occludedCount,
                stripeAperture, flatLowTexture);
        if (meanEpe > 0.5 || borderRaised || occludedCount == 0
                || stripeAperture == 0 || flatLowTexture == 0) {
            throw new AssertionError("flow quality gates failed");
        }
    }

    private static byte[] texture(int width, int height) {
        byte[] pixels = new byte[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                double value = 128 + 55 * Math.sin(x * 0.31) * Math.cos(y * 0.27)
                        + 12 * Math.sin(x * 0.07 + y * 0.11);
                pixels[y * width + x] = (byte) Math.max(0, Math.min(255, Math.round(value)));
            }
        }
        return pixels;
    }

    private static byte[] shift(byte[] source, int width, int height,
                                double dx, double dy, int occluder) {
        byte[] out = new byte[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                double sx = x - dx;
                double sy = y - dy;
                out[y * width + x] = (byte) Math.round(sample(source, width, height, sx, sy));
            }
        }
        if (occluder >= 0) {
            for (int y = 30; y < 60; y++) {
                for (int x = 90; x < 120; x++) {
                    out[y * width + x] = (byte) ((x * 37 + y * 91) % 255);
                }
            }
        }
        return out;
    }

    private static double sample(byte[] source, int width, int height, double x, double y) {
        int x0 = (int) Math.floor(x);
        int y0 = (int) Math.floor(y);
        double fx = x - x0;
        double fy = y - y0;
        int x1 = Math.min(width - 1, Math.max(0, x0 + 1));
        int y1 = Math.min(height - 1, Math.max(0, y0 + 1));
        x0 = Math.min(width - 1, Math.max(0, x0));
        y0 = Math.min(height - 1, Math.max(0, y0));
        double a = (source[y0 * width + x0] & 0xFF) * (1 - fx)
                + (source[y0 * width + x1] & 0xFF) * fx;
        double b = (source[y1 * width + x0] & 0xFF) * (1 - fx)
                + (source[y1 * width + x1] & 0xFF) * fx;
        return a * (1 - fy) + b * fy;
    }

    private static ImageFrame frame(byte[] pixels, int width, int height) {
        return ImageFrame.wrap(width, height, width, PixelFormat.GRAY8,
                ByteBuffer.wrap(pixels), 0, 0L);
    }
}
