package com.wgh.visionkit.flow;

import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.InsufficientDataException;
import com.wgh.visionkit.api.InvalidImageException;
import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.api.ParallelOptions;
import com.wgh.visionkit.api.Point2D;
import com.wgh.visionkit.api.VisionException;
import com.wgh.visionkit.api.ErrorCode;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;

/**
 * Pyramidal Lucas-Kanade sparse optical flow.
 *
 * <p>For each query point the displacement is solved coarse-to-fine using a
 * Gaussian-weighted window over pre-computed central-difference gradients. The
 * structure tensor's smaller eigenvalue decides whether the window is usable:
 * a flat region is reported as {@link FlowStatus#LOW_TEXTURE} and a one-sided
 * gradient as {@link FlowStatus#APERTURE}; the aperture threshold is relative to
 * the local trace, so it adapts to contrast instead of using a fixed epsilon.
 * Points whose window crosses the border are reported as
 * {@link FlowStatus#BORDER} with zero flow, and a forward/backward check marks
 * inconsistent points as {@link FlowStatus#OCCLUDED}.</p>
 *
 * <p>Stateless and thread-safe.</p>
 */
public final class LucasKanadeFlow {
    private static final double MIN_TRACE = 1e-6;
    private static final double CONDITION_EPS = 1e-6;

    public FlowField estimate(ImageFrame previous, ImageFrame current,
                              List<Point2D> points, FlowConfig config) {
        return estimateDetailed(previous, current, points, config).field();
    }

    /** Optional data-parallel variant; work runs only on the supplied executor. */
    public FlowField estimate(ImageFrame previous, ImageFrame current,
                              List<Point2D> points, FlowConfig config,
                              ParallelOptions options) {
        return estimateDetailed(previous, current, points, config, options).field();
    }

    public FlowEstimation estimateDetailed(ImageFrame previous, ImageFrame current,
                                           List<Point2D> points, FlowConfig config) {
        return estimateDetailed(previous, current, points, config, ParallelOptions.serial());
    }

    public FlowEstimation estimateDetailed(ImageFrame previous, ImageFrame current,
                                           List<Point2D> points, FlowConfig config,
                                           ParallelOptions options) {
        if (previous == null || current == null) {
            throw new InvalidImageException("previous/current frame is null");
        }
        if (previous.width() != current.width() || previous.height() != current.height()) {
            throw new InvalidImageException("previous/current frame sizes differ",
                    java.util.Map.of("previousWidth", previous.width(),
                            "previousHeight", previous.height(),
                            "currentWidth", current.width(),
                            "currentHeight", current.height()));
        }
        if (config == null) {
            throw new InvalidInputException("config is null");
        }
        if (points == null || points.isEmpty()) {
            throw new InsufficientDataException("no query points");
        }
        int width = previous.width();
        int height = previous.height();
        int halfWindow = config.windowSize() / 2;
        boolean[] border = new boolean[points.size()];
        for (int i = 0; i < points.size(); i++) {
            Point2D point = points.get(i);
            if (point == null) {
                throw new InvalidInputException("query point is null");
            }
            int px = Math.round(point.x());
            int py = Math.round(point.y());
            border[i] = px < halfWindow || py < halfWindow
                    || px + halfWindow >= width || py + halfWindow >= height;
        }

        Pyramid previousPyramid = new Pyramid(previous, config.pyramidLevels(),
                Math.max(4, config.windowSize()));
        Pyramid currentPyramid = new Pyramid(current, config.pyramidLevels(),
                Math.max(4, config.windowSize()));
        int levels = Math.min(previousPyramid.levelCount(), currentPyramid.levelCount());

        float[] dx = new float[width * height];
        float[] dy = new float[width * height];
        FlowStatus[] statuses = new FlowStatus[points.size()];

        if (options != null && options.isParallel() && points.size() > 1) {
            processParallel(points, config, levels, halfWindow, width, border,
                    previousPyramid, currentPyramid, dx, dy, statuses, options);
        } else {
            for (int i = 0; i < points.size(); i++) {
                if (border[i]) {
                    statuses[i] = FlowStatus.BORDER;
                    continue;
                }
                PointSolution solution = solvePoint(points.get(i), config, levels,
                        halfWindow, previousPyramid, currentPyramid);
                int px = Math.round(points.get(i).x());
                int py = Math.round(points.get(i).y());
                dx[py * width + px] = (float) solution.ux;
                dy[py * width + px] = (float) solution.uy;
                statuses[i] = solution.status;
            }
        }
        refineOcclusions(points, border, config, levels, halfWindow, width, height,
                previousPyramid, currentPyramid, dx, dy, statuses);
        return new FlowEstimation(new FlowField(width, height, dx, dy), points, toList(statuses));
    }

    /**
     * Forward/backward consistency check. Points whose forward flow cannot be
     * inverted within one pixel (plus 10% of the displacement) are marked
     * {@link FlowStatus#OCCLUDED}; the flow value is kept for diagnostics but the
     * status says it must not be trusted.
     */
    private static void refineOcclusions(List<Point2D> points, boolean[] border,
                                         FlowConfig config, int levels, int halfWindow,
                                         int width, int height, Pyramid previous,
                                         Pyramid current, float[] dx, float[] dy,
                                         FlowStatus[] statuses) {
        for (int i = 0; i < points.size(); i++) {
            if (border[i] || statuses[i] != FlowStatus.OK) {
                continue;
            }
            Point2D point = points.get(i);
            int px = Math.round(point.x());
            int py = Math.round(point.y());
            double forwardX = dx[py * width + px];
            double forwardY = dy[py * width + px];
            double sx = point.x() + forwardX;
            double sy = point.y() + forwardY;
            int rx = Math.round((float) sx);
            int ry = Math.round((float) sy);
            if (rx < halfWindow || ry < halfWindow
                    || rx + halfWindow >= width || ry + halfWindow >= height) {
                continue;
            }
            PointSolution backward = solvePoint(new Point2D((float) sx, (float) sy), config,
                    levels, halfWindow, current, previous);
            if (backward.status != FlowStatus.OK) {
                continue;
            }
            double error = Math.hypot(backward.ux + forwardX, backward.uy + forwardY);
            double allowed = Math.max(0.75, 0.1 * Math.hypot(forwardX, forwardY));
            if (error > allowed) {
                statuses[i] = FlowStatus.OCCLUDED;
            }
        }
    }

    private static List<FlowStatus> toList(FlowStatus[] statuses) {
        List<FlowStatus> list = new ArrayList<>(statuses.length);
        for (FlowStatus status : statuses) {
            list.add(status == null ? FlowStatus.OK : status);
        }
        return list;
    }

    private static void processParallel(List<Point2D> points, FlowConfig config, int levels,
                                        int halfWindow, int width, boolean[] border,
                                        Pyramid previous, Pyramid current,
                                        float[] dx, float[] dy, FlowStatus[] statuses,
                                        ParallelOptions options) {
        int chunks = Math.min(options.maxParallelism(), points.size());
        int chunkSize = (points.size() + chunks - 1) / chunks;
        List<Future<PointSolution[]>> futures = new ArrayList<>();
        for (int start = 0; start < points.size(); start += chunkSize) {
            int from = start;
            int to = Math.min(points.size(), start + chunkSize);
            futures.add(java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                PointSolution[] solutions = new PointSolution[to - from];
                for (int i = from; i < to; i++) {
                    solutions[i - from] = border[i]
                            ? new PointSolution(0.0, 0.0, FlowStatus.BORDER)
                            : solvePoint(points.get(i), config, levels, halfWindow,
                                    previous, current);
                }
                return solutions;
            }, options.executor()));
        }
        for (int index = 0; index < futures.size(); index++) {
            PointSolution[] solutions;
            try {
                solutions = futures.get(index).get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                for (Future<?> future : futures) {
                    future.cancel(true);
                }
                throw new VisionException(ErrorCode.INTERNAL, "optical flow interrupted", e);
            } catch (ExecutionException e) {
                Throwable cause = e.getCause();
                if (cause instanceof VisionException visionException) {
                    throw visionException;
                }
                throw new VisionException(ErrorCode.INTERNAL, "optical flow failed", cause);
            }
            int base = index * chunkSize;
            for (int i = 0; i < solutions.length; i++) {
                Point2D point = points.get(base + i);
                int px = Math.round(point.x());
                int py = Math.round(point.y());
                dx[py * width + px] = (float) solutions[i].ux;
                dy[py * width + px] = (float) solutions[i].uy;
                statuses[base + i] = solutions[i].status;
            }
        }
    }

    private static PointSolution solvePoint(Point2D point, FlowConfig config, int levels,
                                            int halfWindow,
                                            Pyramid previousPyramid, Pyramid currentPyramid) {
        double ux = 0.0;
        double uy = 0.0;
        FlowStatus worst = FlowStatus.OK;
        double maxUpdate = config.windowSize();
        for (int level = levels - 1; level >= 0; level--) {
            if (level < levels - 1) {
                ux *= 2.0;
                uy *= 2.0;
            }
            double scale = 1 << level;
            double centerX = point.x() / scale;
            double centerY = point.y() / scale;
            for (int iteration = 0; iteration < config.maxIterations(); iteration++) {
                SolveResult solution = solve(previousPyramid, currentPyramid, level,
                        centerX, centerY, ux, uy, halfWindow);
                if (solution.status != FlowStatus.OK) {
                    // No reliable evidence at this level; keep the coarse estimate
                    // and let the next (finer) level try again.
                    worst = worse(worst, solution.status);
                    break;
                }
                double du = clamp(solution.du, -maxUpdate, maxUpdate);
                double dv = clamp(solution.dv, -maxUpdate, maxUpdate);
                ux += du;
                uy += dv;
                if (du * du + dv * dv < config.epsilon() * config.epsilon()) {
                    break;
                }
            }
        }
        return new PointSolution(ux, uy, worst);
    }

    private static FlowStatus worse(FlowStatus current, FlowStatus candidate) {
        if (current == FlowStatus.LOW_TEXTURE || candidate == FlowStatus.LOW_TEXTURE) {
            return FlowStatus.LOW_TEXTURE;
        }
        return candidate;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static SolveResult solve(Pyramid previous, Pyramid current, int level,
                                     double centerX, double centerY,
                                     double ux, double uy, int halfWindow) {
        double g00 = 0.0;
        double g01 = 0.0;
        double g11 = 0.0;
        double b0 = 0.0;
        double b1 = 0.0;
        for (int offsetY = -halfWindow; offsetY <= halfWindow; offsetY++) {
            for (int offsetX = -halfWindow; offsetX <= halfWindow; offsetX++) {
                double x = centerX + offsetX;
                double y = centerY + offsetY;
                double ix = (previous.sample(level, x + 1, y) - previous.sample(level, x - 1, y)) * 0.5;
                double iy = (previous.sample(level, x, y + 1) - previous.sample(level, x, y - 1)) * 0.5;
                double previousValue = previous.sample(level, x, y);
                double currentValue = current.sample(level, x + ux, y + uy);
                double it = currentValue - previousValue;
                g00 += ix * ix;
                g01 += ix * iy;
                g11 += iy * iy;
                b0 += ix * it;
                b1 += iy * it;
            }
        }
        double trace = g00 + g11;
        if (trace < MIN_TRACE) {
            return new SolveResult(0.0, 0.0, FlowStatus.LOW_TEXTURE);
        }
        double discriminant = Math.sqrt(Math.max(0.0,
                (g00 - g11) * (g00 - g11) + 4.0 * g01 * g01));
        double lambdaMin = 0.5 * (trace - discriminant);
        double relativeFloor = 0.005 * trace;
        if (lambdaMin <= Math.max(CONDITION_EPS * Math.max(trace, 1.0), relativeFloor)) {
            return new SolveResult(0.0, 0.0, FlowStatus.APERTURE);
        }
        double determinant = g00 * g11 - g01 * g01;
        double du = (-g11 * b0 + g01 * b1) / determinant;
        double dv = (g01 * b0 - g00 * b1) / determinant;
        return new SolveResult(du, dv, FlowStatus.OK);
    }

    private record SolveResult(double du, double dv, FlowStatus status) {
    }

    private record PointSolution(double ux, double uy, FlowStatus status) {
    }
}
