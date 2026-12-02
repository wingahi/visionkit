package com.wgh.visionkit.test;

import com.wgh.visionkit.api.Detection;
import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.PixelFormat;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.api.Track;
import com.wgh.visionkit.mot.MotConfig;
import com.wgh.visionkit.mot.MotResult;
import com.wgh.visionkit.mot.MotTracker;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Measures ID switches for two same-sized targets crossing, with and without
 * the colour-signature association cue. Run with plain {@code java}.
 */
public final class MotGapTest {
    public static void main(String[] args) {
        int[] geometry = run(false);
        int[] appearance = run(true);
        System.out.println("MOT crossing: geometrySwitches=" + geometry[0]
                + " appearanceSwitches=" + appearance[0]
                + " | occlusion: geometrySwitches=" + geometry[1]
                + " appearanceSwitches=" + appearance[1]);
        if (appearance[0] > geometry[0] || appearance[1] > geometry[1]) {
            throw new AssertionError("appearance association made ID switches worse");
        }
    }

    private static int[] run(boolean useFrame) {
        return new int[]{crossing(useFrame), occlusion(useFrame)};
    }

    private static int crossing(boolean useFrame) {
        MotTracker tracker = new MotTracker(new MotConfig(30, 1, 0.3f, 0.1f, true, false, 64));
        int width = 120;
        int height = 80;
        int[] lastId = {-1, -1};
        int switches = 0;
        for (int i = 0; i < 21; i++) {
            int redX = 20 + 3 * i;
            int blueX = 80 - 3 * i;
            boolean redVisible = i < 9 || i > 12;
            boolean blueVisible = Math.abs(redX - blueX) >= 24;
            ImageFrame frame = frame(width, height, redX, blueX, redVisible, true);
            List<Detection> detections = new ArrayList<>();
            if (redVisible) {
                detections.add(new Detection(redX, 30, redX + 20, 50, 0.95f, -1));
            }
            detections.add(new Detection(blueX, 30, blueX + 20, 50, 0.95f, -1));
            MotResult result = useFrame
                    ? tracker.update(i, i * 100_000_000L, detections, frame)
                    : tracker.update(i, i * 100_000_000L, detections);
            if (!redVisible) {
                continue;
            }
            // Only sample identities while the targets are visually separated, so
            // the measurement itself is not ambiguous at the overlap.
            if (Math.abs(redX - blueX) < 30) {
                continue;
            }
            int[] ids = nearestIds(result.tracks(), new int[]{redX, blueX}, 30);
            for (int k = 0; k < 2; k++) {
                if (lastId[k] != -1 && ids[k] != -1 && ids[k] != lastId[k]) {
                    switches++;
                }
                if (ids[k] != -1) {
                    lastId[k] = ids[k];
                }
            }
        }
        tracker.close();
        return switches;
    }

    private static int occlusion(boolean useFrame) {
        MotTracker tracker = new MotTracker(new MotConfig(40, 1, 0.3f, 0.1f, true, false, 64));
        int width = 140;
        int height = 80;
        int[] lastId = {-1, -1};
        int switches = 0;
        for (int i = 0; i < 45; i++) {
            boolean visibleA = i < 12 || i > 27;
            int ax = visibleA ? 30 + (i > 27 ? 6 : 0) : -100;
            int bx = 90 + (i < 20 ? -i : 20 - i);
            ImageFrame frame = frame(width, height, ax, bx, visibleA, true);
            List<Detection> detections = new ArrayList<>();
            if (visibleA) {
                detections.add(new Detection(ax, 30, ax + 20, 50, 0.95f, -1));
            }
            detections.add(new Detection(bx, 30, bx + 20, 50, 0.95f, -1));
            MotResult result = useFrame
                    ? tracker.update(i, i * 100_000_000L, detections, frame)
                    : tracker.update(i, i * 100_000_000L, detections);
            if (visibleA) {
                int[] ids = nearestIds(result.tracks(), new int[]{ax, bx}, 30);
                if (lastId[0] != -1 && ids[0] != -1 && ids[0] != lastId[0]) {
                    switches++;
                }
                if (ids[0] != -1) {
                    lastId[0] = ids[0];
                }
            }
        }
        tracker.close();
        return switches;
    }

    private static int[] nearestIds(List<Track> tracks, int[] centersX, int centerY) {
        int[] ids = {-1, -1};
        double[] best = {Double.MAX_VALUE, Double.MAX_VALUE};
        for (Track track : tracks) {
            Rect box = track.bbox();
            double cx = box.center().x();
            double cy = box.center().y();
            for (int k = 0; k < 2; k++) {
                double distance = Math.hypot(cx - (centersX[k] + 10), cy - (centerY + 10));
                if (distance < best[k]) {
                    best[k] = distance;
                    ids[k] = track.trackId();
                }
            }
        }
        return ids;
    }

    private static ImageFrame frame(int width, int height, int redX, int blueX,
                                    boolean drawRed, boolean drawBlue) {
        byte[] rgb = new byte[width * height * 3];
        for (int i = 0; i < width * height; i++) {
            rgb[i * 3] = (byte) 245;
            rgb[i * 3 + 1] = (byte) 245;
            rgb[i * 3 + 2] = (byte) 245;
        }
        if (drawRed) {
            fill(rgb, width, redX, 30, 20, 20, 220, 30, 30);
        }
        if (drawBlue) {
            fill(rgb, width, blueX, 30, 20, 20, 30, 60, 210);
        }
        return ImageFrame.wrap(width, height, width * 3, PixelFormat.RGB24,
                ByteBuffer.wrap(rgb), 0, 0L);
    }

    private static void fill(byte[] rgb, int width, int x, int y, int w, int h,
                             int r, int g, int b) {
        for (int yy = Math.max(0, y); yy < Math.min(y + h, rgb.length / 3 / width); yy++) {
            for (int xx = Math.max(0, x); xx < Math.min(x + w, width); xx++) {
                int index = (yy * width + xx) * 3;
                rgb[index] = (byte) r;
                rgb[index + 1] = (byte) g;
                rgb[index + 2] = (byte) b;
            }
        }
    }
}
