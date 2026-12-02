package com.wgh.visionkit.test;

import com.wgh.visionkit.anomaly.RpcaConfig;
import com.wgh.visionkit.anomaly.RpcaDetector;
import com.wgh.visionkit.anomaly.RpcaResult;
import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.Mask;
import com.wgh.visionkit.api.PixelFormat;

import java.nio.ByteBuffer;

/**
 * Baseline/after measurement for low-rank surface defects: four uniform bright
 * lines crossing tile seams, plus a bright block. Prints pixel precision/recall/F1,
 * blob count and per-line hit rate. Run with plain {@code java}; exit code 1 when
 * the F1 is below 0.9 so it can gate a change.
 */
public final class RpcaGapTest {
    public static void main(String[] args) {
        int width = 120;
        int height = 120;
        byte[] gray = new byte[width * height];
        java.util.Arrays.fill(gray, (byte) 170);
        boolean[] truth = new boolean[width * height];

        // Four 2-px bright lines crossing 32-px tile seams, none intersecting.
        line(gray, truth, width, true, 30, 8, 50, 2);
        line(gray, truth, width, true, 90, 70, 112, 2);
        line(gray, truth, width, false, 30, 60, 112, 2);
        line(gray, truth, width, false, 90, 8, 60, 2);
        // One uniform block, also split by tile seams.
        for (int y = 52; y < 70; y++) {
            for (int x = 52; x < 70; x++) {
                gray[y * width + x] = (byte) 235;
                truth[y * width + x] = true;
            }
        }
        ImageFrame frame = ImageFrame.wrap(width, height, width, PixelFormat.GRAY8,
                ByteBuffer.wrap(gray), 0, 0L);
        RpcaResult result = new RpcaDetector().detect(frame,
                new RpcaConfig(32, -1.0, 300, 1e-7, 8.0, 4,
                        com.wgh.visionkit.api.LinearAlgebraBackend.PURE_JAVA));
        Mask mask = result.defectMask();
        int tp = 0;
        int fp = 0;
        int fn = 0;
        for (int i = 0; i < truth.length; i++) {
            boolean actual = mask.get(i % width, i / width);
            if (actual && truth[i]) {
                tp++;
            } else if (actual) {
                fp++;
            } else if (truth[i]) {
                fn++;
            }
        }
        double precision = tp / (double) Math.max(1, tp + fp);
        double recall = tp / (double) Math.max(1, tp + fn);
        double f1 = 2 * precision * recall / Math.max(1e-9, precision + recall);
        int[] hits = new int[5];
        int[] totals = new int[5];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (!truth[y * width + x]) {
                    continue;
                }
                int index;
                if (x >= 52 && x < 70 && y >= 52 && y < 70) {
                    index = 4;
                } else if (y == 30 || y == 31) {
                    index = 0;
                } else if (y == 90 || y == 91) {
                    index = 1;
                } else if (x == 30 || x == 31) {
                    index = 2;
                } else {
                    index = 3;
                }                totals[index]++;
                if (mask.get(x, y)) {
                    hits[index]++;
                }
            }
        }
        int linesHit = 0;
        for (int i = 0; i < 4; i++) {
            if (totals[i] > 0 && hits[i] >= 0.5 * totals[i]) {
                linesHit++;
            }
        }
        System.out.printf("RPCA lines: P=%.3f R=%.3f F1=%.3f blobs=%d linesHit=%d/4 "
                        + "blockRecall=%.2f score=%.4f%n",
                precision, recall, f1, result.blobs().size(), linesHit,
                hits[4] / (double) Math.max(1, totals[4]), result.imageScore());
        for (com.wgh.visionkit.segmentation.Blob blob : result.blobs()) {
            System.out.println("  blob area=" + blob.area() + " bbox=" + blob.bbox());
        }
        if (f1 < 0.9) {
            System.exit(1);
        }
    }

    private static void line(byte[] gray, boolean[] truth, int width, boolean horizontal,
                             int fixed, int from, int to, int thickness) {
        for (int p = from; p < to; p++) {
            for (int t = 0; t < thickness; t++) {
                int x = horizontal ? p : fixed + t;
                int y = horizontal ? fixed + t : p;
                gray[y * width + x] = (byte) 235;
                truth[y * width + x] = true;
            }
        }
    }
}
