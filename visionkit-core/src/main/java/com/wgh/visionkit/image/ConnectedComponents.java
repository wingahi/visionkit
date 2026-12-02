package com.wgh.visionkit.image;

import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.api.Mask;
import com.wgh.visionkit.api.ParallelOptions;
import com.wgh.visionkit.api.Point2D;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.api.ResourceLimitException;
import com.wgh.visionkit.segmentation.Blob;
import com.wgh.visionkit.segmentation.PreciseBlob;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;

/**
 * 4-connected component labelling on a binary mask.
 *
 * <p>Stateless and thread-safe. Blob count above {@code maxBlobs} raises
 * {@link ResourceLimitException} instead of silently truncating.</p>
 *
 * <p>Coordinate convention: a pixel {@code (x, y)} covers the half-open cell
 * {@code [x, x+1) x [y, y+1)} and its centre is {@code (x+0.5, y+0.5)}.
 * Centroids are reported in that centre coordinate system and bounding boxes are
 * half-open edge coordinates, so for a fully covered 10x10 block at the origin
 * the centroid and the box centre coincide at {@code (5, 5)}.</p>
 */
public final class ConnectedComponents {
    private ConnectedComponents() {
    }

    public static List<Blob> label(Mask mask, int minArea, int maxBlobs) {
        return label(mask, minArea, maxBlobs, null);
    }

    /**
     * Labelling with optional data parallelism. When {@code options} carries an
     * executor, the image is split into horizontal bands, each band is labelled
     * on the caller's executor, and bands are merged through a union-find pass
     * on the boundary rows.
     */
    public static List<Blob> label(Mask mask, int minArea, int maxBlobs, ParallelOptions options) {
        if (mask == null) {
            throw new InvalidInputException("mask is null");
        }
        if (minArea < 0 || maxBlobs <= 0) {
            throw new InvalidInputException("invalid minArea/maxBlobs");
        }
        byte[] data = mask.toByteArray();
        List<Blob> blobs = (options != null && options.isParallel())
                ? labelParallel(mask, data, options)
                : labelSerial(data, mask.width(), mask.height());
        List<Blob> filtered = new ArrayList<>();
        for (Blob blob : blobs) {
            if (blob.area() >= minArea) {
                filtered.add(blob);
            }
        }
        filtered.sort(Comparator.comparingInt(Blob::area).reversed());
        if (filtered.size() > maxBlobs) {
            throw new ResourceLimitException(
                    "connected component count " + filtered.size() + " exceeds maxBlobs " + maxBlobs);
        }
        return filtered;
    }

    /**
     * Sub-pixel blob geometry from a per-pixel coverage field.
     *
     * <p>{@code coverage} must hold one value in {@code [0,1]} per pixel and is
     * the fraction of the pixel cell covered by the object (anti-aliased edge
     * coverage). Components are still defined by {@code mask}; the coverage only
     * refines area, centroid and bounding box. A pixel is foreground when its
     * coverage is {@code >= 0.5}, the same threshold the segmenter uses to build
     * {@code mask}, so the two outputs always agree on membership.</p>
     *
     * <p>The bounding box is estimated from the coverage of boundary pixels via
     * area conservation: for a foreground pixel {@code x} whose left neighbour is
     * not part of the component, the edge is at {@code x + 1 - coverage}; the
     * right edge is {@code x + coverage}. This removes the integer stair-step
     * without assuming a particular filter kernel.</p>
     */
    public static List<PreciseBlob> labelPrecise(Mask mask, float[] coverage,
                                                 int minArea, int maxBlobs) {
        if (mask == null) {
            throw new InvalidInputException("mask is null");
        }
        if (coverage == null || coverage.length != mask.width() * mask.height()) {
            throw new InvalidInputException("coverage must have width*height elements");
        }
        if (minArea < 0 || maxBlobs <= 0) {
            throw new InvalidInputException("invalid minArea/maxBlobs");
        }
        return labelPrecise(labelMap(mask), mask.width(), mask.height(), coverage,
                minArea, maxBlobs);
    }

    /**
     * Same as {@link #labelPrecise(Mask, float[], int, int)} but reuses an
     * existing label map, so callers that already labelled the mask do not pay
     * for a second connected-component pass.
     */
    public static List<PreciseBlob> labelPrecise(int[] labels, int width, int height,
                                                 float[] coverage, int minArea, int maxBlobs) {
        if (labels == null || labels.length != width * height) {
            throw new InvalidInputException("labels must have width*height elements");
        }
        if (coverage == null || coverage.length != width * height) {
            throw new InvalidInputException("coverage must have width*height elements");
        }
        if (minArea < 0 || maxBlobs <= 0) {
            throw new InvalidInputException("invalid minArea/maxBlobs");
        }
        int components = 0;
        for (int label : labels) {
            components = Math.max(components, label);
        }
        List<Component> blobs = new ArrayList<>(components);
        for (int i = 0; i < components; i++) {
            blobs.add(new Component());
        }
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int index = y * width + x;
                int label = labels[index];
                if (label != 0) {
                    blobs.get(label - 1).add(x, y, clamp(coverage[index]));
                }
            }
        }
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int index = y * width + x;
                int label = labels[index];
                if (label == 0) {
                    continue;
                }
                Component component = blobs.get(label - 1);
                float a = clamp(coverage[index]);
                boolean leftOpen = x == 0 || labels[index - 1] != label;
                boolean rightOpen = x + 1 >= width || labels[index + 1] != label;
                boolean topOpen = y == 0 || labels[index - width] != label;
                boolean bottomOpen = y + 1 >= height || labels[index + width] != label;
                if (leftOpen) {
                    component.minX = Math.min(component.minX, x == 0 ? 0f : x + 1 - a);
                }
                if (rightOpen) {
                    component.maxX = Math.max(component.maxX,
                            x + 1 == width ? width : x + a);
                }
                if (topOpen) {
                    component.minY = Math.min(component.minY, y == 0 ? 0f : y + 1 - a);
                }
                if (bottomOpen) {
                    component.maxY = Math.max(component.maxY,
                            y + 1 == height ? height : y + a);
                }
            }
        }
        List<PreciseBlob> filtered = new ArrayList<>(components);
        for (Component component : blobs) {
            if (component.pixelCount == 0) {
                // Labels are allocated from the maximum id; a gap in the numbering
                // leaves an empty component whose bounds were never initialised.
                continue;
            }
            PreciseBlob blob = component.toBlob();
            if (blob.pixelCount() >= minArea) {
                filtered.add(blob);
            }
        }
        filtered.sort(Comparator.comparingInt(PreciseBlob::pixelCount).reversed());
        if (filtered.size() > maxBlobs) {
            throw new ResourceLimitException(
                    "connected component count " + filtered.size() + " exceeds maxBlobs " + maxBlobs);
        }
        return filtered;
    }

    /**
     * Raw 4-connected label map: {@code result[y*width+x]} is a positive
     * component id, or {@code 0} for background. Components are numbered in
     * raster order starting at 1.
     */
    public static int[] labelMap(Mask mask) {
        if (mask == null) {
            throw new InvalidInputException("mask is null");
        }
        int width = mask.width();
        int height = mask.height();
        byte[] data = mask.toByteArray();
        int[] labels = new int[width * height];
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        int next = 1;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int start = y * width + x;
                if (labels[start] != 0 || data[start] == 0) {
                    continue;
                }
                int label = next++;
                labels[start] = label;
                queue.add(start);
                while (!queue.isEmpty()) {
                    int idx = queue.poll();
                    int px = idx % width;
                    int py = idx / width;
                    if (px > 0) {
                        tryVisit(data, labels, queue, idx - 1, label);
                    }
                    if (px + 1 < width) {
                        tryVisit(data, labels, queue, idx + 1, label);
                    }
                    if (py > 0) {
                        tryVisit(data, labels, queue, idx - width, label);
                    }
                    if (py + 1 < height) {
                        tryVisit(data, labels, queue, idx + width, label);
                    }
                }
            }
        }
        return labels;
    }

    private static float clamp(float value) {
        if (value < 0f) {
            return 0f;
        }
        return Math.min(value, 1f);
    }

    private static void tryVisit(byte[] data, int[] labels, ArrayDeque<Integer> queue,
                                 int index, int label) {
        if (labels[index] == 0 && data[index] != 0) {
            labels[index] = label;
            queue.add(index);
        }
    }

    private static List<Blob> labelSerial(byte[] data, int width, int height) {
        boolean[] visited = new boolean[width * height];
        List<Blob> blobs = new ArrayList<>();
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int start = y * width + x;
                if (visited[start] || data[start] == 0) {
                    continue;
                }
                visited[start] = true;
                queue.add(start);
                int area = 0;
                int minX = x;
                int minY = y;
                int maxX = x;
                int maxY = y;
                long sumX = 0;
                long sumY = 0;
                while (!queue.isEmpty()) {
                    int idx = queue.poll();
                    int px = idx % width;
                    int py = idx / width;
                    area++;
                    sumX += px;
                    sumY += py;
                    minX = Math.min(minX, px);
                    minY = Math.min(minY, py);
                    maxX = Math.max(maxX, px);
                    maxY = Math.max(maxY, py);
                    if (px > 0) {
                        int n = idx - 1;
                        if (!visited[n] && data[n] != 0) {
                            visited[n] = true;
                            queue.add(n);
                        }
                    }
                    if (px + 1 < width) {
                        int n = idx + 1;
                        if (!visited[n] && data[n] != 0) {
                            visited[n] = true;
                            queue.add(n);
                        }
                    }
                    if (py > 0) {
                        int n = idx - width;
                        if (!visited[n] && data[n] != 0) {
                            visited[n] = true;
                            queue.add(n);
                        }
                    }
                    if (py + 1 < height) {
                        int n = idx + width;
                        if (!visited[n] && data[n] != 0) {
                            visited[n] = true;
                            queue.add(n);
                        }
                    }
                }
                blobs.add(toBlob(area, minX, minY, maxX, maxY, sumX, sumY));
            }
        }
        return blobs;
    }

    private static List<Blob> labelParallel(Mask mask, byte[] data, ParallelOptions options) {
        int width = mask.width();
        int height = mask.height();
        int requested = Math.min(options.maxParallelism(), height);
        int bandHeight = (height + requested - 1) / requested;
        List<BandRange> ranges = new ArrayList<>();
        for (int y0 = 0; y0 < height; y0 += bandHeight) {
            ranges.add(new BandRange(y0, Math.min(height, y0 + bandHeight)));
        }
        int idsPerBand = width * height;
        List<Future<BandResult>> futures = new ArrayList<>();
        for (int i = 0; i < ranges.size(); i++) {
            BandRange range = ranges.get(i);
            int idBase = i * idsPerBand;
            futures.add(java.util.concurrent.CompletableFuture.supplyAsync(
                    () -> labelBand(mask, data, range, idBase), options.executor()));
        }
        List<BandResult> results = new ArrayList<>();
        try {
            for (Future<BandResult> future : futures) {
                results.add(future.get());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            for (Future<BandResult> future : futures) {
                future.cancel(true);
            }
            throw new com.wgh.visionkit.api.VisionException(
                    com.wgh.visionkit.api.ErrorCode.INTERNAL,
                    "connected component labelling interrupted", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof com.wgh.visionkit.api.VisionException visionException) {
                throw visionException;
            }
            throw new com.wgh.visionkit.api.VisionException(
                    com.wgh.visionkit.api.ErrorCode.INTERNAL,
                    "connected component labelling failed", cause);
        }

        Map<Integer, Integer> parents = new HashMap<>();
        for (int i = 1; i < results.size(); i++) {
            int[] upper = results.get(i - 1).labels;
            int[] lower = results.get(i).labels;
            BandRange upperRange = ranges.get(i - 1);
            int upperRow = upperRange.y1 - 1 - upperRange.y0;
            for (int x = 0; x < width; x++) {
                int a = upper[upperRow * width + x];
                int b = lower[x];
                if (a != 0 && b != 0) {
                    union(parents, a, b);
                }
            }
        }

        Map<Integer, Stats> merged = new HashMap<>();
        for (BandResult result : results) {
            for (Map.Entry<Integer, Stats> entry : result.stats.entrySet()) {
                int root = find(parents, entry.getKey());
                merged.merge(root, entry.getValue(), Stats::merge);
            }
        }
        List<Blob> blobs = new ArrayList<>(merged.size());
        for (Stats stats : merged.values()) {
            blobs.add(stats.toBlob());
        }
        return blobs;
    }

    private static BandResult labelBand(Mask mask, byte[] data, BandRange range, int idBase) {
        int width = mask.width();
        int height = range.y1 - range.y0;
        int[] labels = new int[width * (range.y1 - range.y0)];
        Map<Integer, Stats> stats = new HashMap<>();
        int nextId = idBase + 1;
        int offset = range.y0 * width;
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        for (int y = range.y0; y < range.y1; y++) {
            for (int x = 0; x < width; x++) {
                int local = (y - range.y0) * width + x;
                if (labels[local] != 0 || data[y * width + x] == 0) {
                    continue;
                }
                int id = nextId++;
                labels[local] = id;
                queue.add(local);
                Stats bandStats = new Stats();
                while (!queue.isEmpty()) {
                    int idx = queue.poll();
                    int px = idx % width;
                    int py = idx / width;
                    int absoluteY = range.y0 + py;
                    bandStats.add(px, absoluteY);
                    if (px > 0) {
                        tryVisitBand(data, labels, queue, idx - 1, offset, id);
                    }
                    if (px + 1 < width) {
                        tryVisitBand(data, labels, queue, idx + 1, offset, id);
                    }
                    if (py > 0) {
                        tryVisitBand(data, labels, queue, idx - width, offset, id);
                    }
                    if (py + 1 < height) {
                        tryVisitBand(data, labels, queue, idx + width, offset, id);
                    }
                }
                stats.put(id, bandStats);
            }
        }
        return new BandResult(labels, stats);
    }

    private static void tryVisitBand(byte[] data, int[] labels, ArrayDeque<Integer> queue,
                                     int index, int offset, int id) {
        if (labels[index] == 0 && data[index + offset] != 0) {
            labels[index] = id;
            queue.add(index);
        }
    }

    private static int find(Map<Integer, Integer> parents, int value) {
        Integer parent = parents.get(value);
        if (parent == null || parent == value) {
            parents.putIfAbsent(value, value);
            return value;
        }
        int root = find(parents, parent);
        parents.put(value, root);
        return root;
    }

    private static void union(Map<Integer, Integer> parents, int a, int b) {
        int ra = find(parents, a);
        int rb = find(parents, b);
        if (ra != rb) {
            parents.put(Math.max(ra, rb), Math.min(ra, rb));
        }
    }

    private static Blob toBlob(int area, int minX, int minY, int maxX, int maxY,
                               long sumX, long sumY) {
        float cx = (float) (sumX / (double) area + 0.5);
        float cy = (float) (sumY / (double) area + 0.5);
        return new Blob(new Rect(minX, minY, maxX + 1, maxY + 1), area, new Point2D(cx, cy));
    }

    private record BandRange(int y0, int y1) {
    }

    private record BandResult(int[] labels, Map<Integer, Stats> stats) {
    }

    private static final class Component {
        private int pixelCount;
        private double coverageSum;
        private double weightedX;
        private double weightedY;
        private float minX = Float.MAX_VALUE;
        private float minY = Float.MAX_VALUE;
        private float maxX = -Float.MAX_VALUE;
        private float maxY = -Float.MAX_VALUE;
        private int pixelMinX = Integer.MAX_VALUE;
        private int pixelMinY = Integer.MAX_VALUE;
        private int pixelMaxX = Integer.MIN_VALUE;
        private int pixelMaxY = Integer.MIN_VALUE;

        private void add(int x, int y, float coverage) {
            pixelCount++;
            coverageSum += coverage;
            weightedX += coverage * (x + 0.5);
            weightedY += coverage * (y + 0.5);
            pixelMinX = Math.min(pixelMinX, x);
            pixelMinY = Math.min(pixelMinY, y);
            pixelMaxX = Math.max(pixelMaxX, x + 1);
            pixelMaxY = Math.max(pixelMaxY, y + 1);
        }

        private PreciseBlob toBlob() {
            double area = coverageSum > 1e-9 ? coverageSum : pixelCount;
            double cx = coverageSum > 1e-9 ? weightedX / coverageSum
                    : (pixelMinX + pixelMaxX) * 0.5;
            double cy = coverageSum > 1e-9 ? weightedY / coverageSum
                    : (pixelMinY + pixelMaxY) * 0.5;
            float x1 = minX == Float.MAX_VALUE ? pixelMinX : minX;
            float y1 = minY == Float.MAX_VALUE ? pixelMinY : minY;
            float x2 = maxX == -Float.MAX_VALUE ? pixelMaxX : maxX;
            float y2 = maxY == -Float.MAX_VALUE ? pixelMaxY : maxY;
            // Coverage-derived edges are clamped to the integer pixel extent; a
            // boundary pixel with coverage < 0.5 can otherwise produce x2 < x1.
            x1 = Math.max(pixelMinX, Math.min(x1, pixelMaxX));
            x2 = Math.min(pixelMaxX, Math.max(x2, pixelMinX));
            y1 = Math.max(pixelMinY, Math.min(y1, pixelMaxY));
            y2 = Math.min(pixelMaxY, Math.max(y2, pixelMinY));
            if (x2 < x1) {
                float middle = (x1 + x2) * 0.5f;
                x1 = middle;
                x2 = middle;
            }
            if (y2 < y1) {
                float middle = (y1 + y2) * 0.5f;
                y1 = middle;
                y2 = middle;
            }
            return new PreciseBlob(new Rect(x1, y1, x2, y2), area,
                    new Point2D((float) cx, (float) cy), pixelCount);
        }
    }

    private static final class Stats {
        private int area;
        private int minX = Integer.MAX_VALUE;
        private int minY = Integer.MAX_VALUE;
        private int maxX = Integer.MIN_VALUE;
        private int maxY = Integer.MIN_VALUE;
        private long sumX;
        private long sumY;

        private void add(int x, int y) {
            area++;
            sumX += x;
            sumY += y;
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
        }

        private static Stats merge(Stats a, Stats b) {
            Stats out = new Stats();
            out.area = a.area + b.area;
            out.sumX = a.sumX + b.sumX;
            out.sumY = a.sumY + b.sumY;
            out.minX = Math.min(a.minX, b.minX);
            out.minY = Math.min(a.minY, b.minY);
            out.maxX = Math.max(a.maxX, b.maxX);
            out.maxY = Math.max(a.maxY, b.maxY);
            return out;
        }

        private Blob toBlob() {
            return ConnectedComponents.toBlob(area, minX, minY, maxX, maxY, sumX, sumY);
        }
    }
}
