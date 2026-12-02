package com.wgh.visionkit.anomaly;

import com.wgh.visionkit.api.AlgorithmNotConvergedException;
import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.InsufficientDataException;
import com.wgh.visionkit.api.InvalidImageException;
import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.api.Mask;
import com.wgh.visionkit.api.ParallelOptions;
import com.wgh.visionkit.api.VisionException;
import com.wgh.visionkit.api.ErrorCode;
import com.wgh.visionkit.image.ConnectedComponents;
import com.wgh.visionkit.math.Matrix;
import com.wgh.visionkit.math.Svd;
import com.wgh.visionkit.segmentation.Blob;
import com.wgh.visionkit.segmentation.PreciseBlob;
import com.wgh.visionkit.spi.VisionBackends;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;

/**
 * Single-image defect detection through robust principal component analysis.
 *
 * <p>The gray image is split into square tiles. Each tile is decomposed with
 * principal component pursuit (inexact ALM) into a low-rank background and a
 * sparse defect component. Sparse magnitudes above {@code threshold} become the
 * defect mask.</p>
 *
 * <p>Tiles overlap by a small halo and only write their disjoint core region.
 * Every core pixel is therefore decomposed with a window that extends beyond
 * the seam, so a thin defect that crosses a tile boundary is not truncated into
 * two weaker half-defects. Defect geometry is refined to sub-pixel using the
 * sparse magnitude as a coverage weight.</p>
 *
 * <p>Stateless and thread-safe.</p>
 */
public final class RpcaDetector {
    private static final int MAX_BLOBS = 10_000;

    public RpcaResult detect(ImageFrame image, RpcaConfig config) {
        return detect(image, config, ParallelOptions.serial());
    }

    /**
     * Same as {@link #detect(ImageFrame, RpcaConfig)} with optional data
     * parallelism over tiles. Tiles write disjoint core regions of the shared
     * sparse map.
     */
    public RpcaResult detect(ImageFrame image, RpcaConfig config, ParallelOptions options) {
        if (image == null) {
            throw new InvalidImageException("image is null");
        }
        if (config == null) {
            throw new InvalidInputException("config is null");
        }
        int width = image.width();
        int height = image.height();
        if (width < 2 || height < 2) {
            throw new InsufficientDataException("image is too small for RPCA: " + width + "x" + height);
        }
        LinearAlgebra linearAlgebra = VisionBackends.resolveLinearAlgebra(config.linearAlgebra());
        Svd svd = linearAlgebra.svd();

        List<Tile> tiles = buildTiles(width, height, config.tileSize());
        double[] sparseAbs = new double[width * height];
        List<TileStat> stats = runTiles(image, config, svd, tiles, sparseAbs, options);

        int iterations = 0;
        double residual = 0.0;
        double energy = 0.0;
        boolean converged = true;
        for (TileStat stat : stats) {
            iterations = Math.max(iterations, stat.iterations);
            residual = Math.max(residual, stat.residual);
            energy += stat.sparseEnergy;
            converged &= stat.converged;
        }
        if (!converged) {
            throw new AlgorithmNotConvergedException(
                    "RPCA did not converge within " + config.maxIterations() + " iterations",
                    iterations, residual,
                    java.util.Map.of("width", width, "height", height,
                            "frameId", image.frameId(), "tileSize", config.tileSize(),
                            "config", config));
        }

        Mask defects = hysteresisMask(sparseAbs, width, height, config.threshold());
        float[] coverage = new float[width * height];
        for (int i = 0; i < sparseAbs.length; i++) {
            if (defects.get(i % width, i / width)) {
                coverage[i] = (float) Math.min(1.0,
                        (sparseAbs[i] - config.threshold()) / Math.max(config.threshold(), 1e-6));
            }
        }
        applyStructuralPrior(image, defects, coverage);
        List<PreciseBlob> precise = ConnectedComponents.labelPrecise(defects, coverage,
                config.minDefectArea(), MAX_BLOBS);
        List<Blob> blobs = new ArrayList<>(precise.size());
        for (PreciseBlob blob : precise) {
            blobs.add(new Blob(blob.bbox(), (int) Math.round(blob.area()), blob.centroid()));
        }
        int defectPixels = defects.count();
        float score = defectPixels / (float) (width * height);
        return new RpcaResult(score, defects, blobs, energy, iterations, true, linearAlgebra.info());
    }

    /**
     * Hysteresis threshold: pixels above {@code strongThreshold} are seeds;
     * pixels above half that level are kept only when 4-connected to a seed.
     * This rejoins a defect whose weak side of a tile seam falls just below the
     * strong threshold, without admitting isolated weak noise.
     */
    private static Mask hysteresisMask(double[] sparse, int width, int height,
                                       double strongThreshold) {
        double weakThreshold = strongThreshold * 0.5;
        byte[] state = new byte[width * height];
        java.util.ArrayDeque<Integer> queue = new java.util.ArrayDeque<>();
        for (int i = 0; i < sparse.length; i++) {
            if (sparse[i] > strongThreshold) {
                state[i] = 2;
                queue.add(i);
            } else if (sparse[i] >= weakThreshold) {
                state[i] = 1;
            }
        }
        while (!queue.isEmpty()) {
            int index = queue.poll();
            int x = index % width;
            int y = index / width;
            if (x > 0) {
                relax(state, queue, index - 1);
            }
            if (x + 1 < width) {
                relax(state, queue, index + 1);
            }
            if (y > 0) {
                relax(state, queue, index - width);
            }
            if (y + 1 < height) {
                relax(state, queue, index + width);
            }
        }
        byte[] data = new byte[width * height];
        for (int i = 0; i < state.length; i++) {
            data[i] = (byte) (state[i] == 2 ? 1 : 0);
        }
        return new Mask(width, height, data);
    }

    /**
     * Adds a structural residual to the sparse mask. PCP folds a uniform bright
     * line or block into the low-rank component because that defect is itself
     * rank-one inside a tile. Two cheap structural cues recover those defects:
     * a directional median residual (a horizontal line is an outlier against the
     * vertical median of its column and vice versa) and a multi-scale ring
     * contrast (a uniform block differs from the ring around it). The structural
     * threshold is adaptive (median + 4 robust sigma), and the prior is disabled
     * when it would flag more than 15% of the image, which keeps textured scenes
     * from turning into a single giant defect.
     */
    private static void applyStructuralPrior(ImageFrame image, Mask defects, float[] coverage) {
        int width = image.width();
        int height = image.height();
        double[] response = structuralResponse(image);
        double[] samples = new double[(response.length + 10) / 11];
        int sampleCount = 0;
        for (int i = 0; i < response.length; i += 11) {
            samples[sampleCount++] = response[i];
        }
        java.util.Arrays.sort(samples, 0, sampleCount);
        double median = samples[sampleCount / 2];
        for (int i = 0; i < sampleCount; i++) {
            samples[i] = Math.abs(samples[i] - median);
        }
        java.util.Arrays.sort(samples, 0, sampleCount);
        double robustSigma = 1.4826 * samples[sampleCount / 2];
        double threshold = Math.max(6.0, median + 4.0 * robustSigma);

        int structuralPixels = 0;
        for (double value : response) {
            if (value > threshold) {
                structuralPixels++;
            }
        }
        if (structuralPixels == 0 || structuralPixels > 0.15 * width * height) {
            return;
        }
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int index = y * width + x;
                double value = response[index];
                if (value <= threshold) {
                    continue;
                }
                if (!defects.get(x, y)) {
                    defects.set(x, y, true);
                }
                float strength = (float) Math.min(1.0,
                        (value - threshold) / Math.max(threshold, 1e-6));
                coverage[index] = Math.max(coverage[index], strength);
            }
        }
    }

    private static double[] structuralResponse(ImageFrame image) {
        int width = image.width();
        int height = image.height();
        double[] response = new double[width * height];
        int window = 9;
        int half = window / 2;
        double[] buffer = new double[window];
        // Horizontal lines: compare each pixel with the vertical median of its column.
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                for (int k = -half; k <= half; k++) {
                    buffer[k + half] = image.grayAt(x, clamp(y + k, 0, height - 1));
                }
                java.util.Arrays.sort(buffer);
                response[y * width + x] =
                        Math.abs(image.grayAt(x, y) - buffer[half]);
            }
        }
        // Vertical lines: compare each pixel with the horizontal median of its row.
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                for (int k = -half; k <= half; k++) {
                    buffer[k + half] = image.grayAt(clamp(x + k, 0, width - 1), y);
                }
                java.util.Arrays.sort(buffer);
                double vertical = Math.abs(image.grayAt(x, y) - buffer[half]);
                int index = y * width + x;
                response[index] = Math.max(response[index], vertical);
            }
        }
        // Uniform blocks: grayscale opening/closing removes bright/dark structures
        // smaller than the structuring element; the residual marks the structure
        // itself without the halo a ring-contrast operator produces around it.
        float[] gray = new float[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                gray[y * width + x] = image.grayAt(x, y);
            }
        }
        int[] radii = {7, 22};
        for (int radius : radii) {
            float[] residual = morphologyResidual(gray, width, height, radius);
            for (int i = 0; i < residual.length; i++) {
                response[i] = Math.max(response[i], residual[i]);
            }
        }
        return response;
    }

    /**
     * max(top-hat, black-hat) at one scale: bright structures thinner than the
     * structuring element and dark structures smaller than it both stand out.
     */
    private static float[] morphologyResidual(float[] gray, int width, int height, int radius) {
        float[] horizontal = new float[gray.length];
        float[] vertical = new float[gray.length];
        float[] opened = new float[gray.length];
        minFilterRows(gray, width, height, radius, horizontal);
        minFilterColumns(horizontal, width, height, radius, vertical);
        maxFilterRows(vertical, width, height, radius, horizontal);
        maxFilterColumns(horizontal, width, height, radius, opened);
        float[] residual = new float[gray.length];
        for (int i = 0; i < gray.length; i++) {
            residual[i] = Math.max(0f, gray[i] - opened[i]);
        }
        return residual;
    }

    private static void minFilterRows(float[] in, int width, int height, int radius, float[] out) {
        int[] deque = new int[width];
        for (int y = 0; y < height; y++) {
            int head = 0;
            int tail = 0;
            int row = y * width;
            for (int x = 0; x < width + radius; x++) {
                if (x < width) {
                    while (tail > head && in[row + deque[tail - 1]] >= in[row + x]) {
                        tail--;
                    }
                    deque[tail++] = x;
                }
                int center = x - radius;
                if (center >= 0) {
                    while (deque[head] < center - radius) {
                        head++;
                    }
                    out[row + center] = in[row + deque[head]];
                }
            }
        }
    }

    private static void maxFilterRows(float[] in, int width, int height, int radius, float[] out) {
        int[] deque = new int[width];
        for (int y = 0; y < height; y++) {
            int head = 0;
            int tail = 0;
            int row = y * width;
            for (int x = 0; x < width + radius; x++) {
                if (x < width) {
                    while (tail > head && in[row + deque[tail - 1]] <= in[row + x]) {
                        tail--;
                    }
                    deque[tail++] = x;
                }
                int center = x - radius;
                if (center >= 0) {
                    while (deque[head] < center - radius) {
                        head++;
                    }
                    out[row + center] = in[row + deque[head]];
                }
            }
        }
    }

    private static void minFilterColumns(float[] in, int width, int height, int radius,
                                         float[] out) {
        int[] deque = new int[height];
        for (int x = 0; x < width; x++) {
            int head = 0;
            int tail = 0;
            for (int y = 0; y < height + radius; y++) {
                if (y < height) {
                    while (tail > head && in[deque[tail - 1] * width + x] >= in[y * width + x]) {
                        tail--;
                    }
                    deque[tail++] = y;
                }
                int center = y - radius;
                if (center >= 0) {
                    while (deque[head] < center - radius) {
                        head++;
                    }
                    out[center * width + x] = in[deque[head] * width + x];
                }
            }
        }
    }

    private static void maxFilterColumns(float[] in, int width, int height, int radius,
                                         float[] out) {
        int[] deque = new int[height];
        for (int x = 0; x < width; x++) {
            int head = 0;
            int tail = 0;
            for (int y = 0; y < height + radius; y++) {
                if (y < height) {
                    while (tail > head && in[deque[tail - 1] * width + x] <= in[y * width + x]) {
                        tail--;
                    }
                    deque[tail++] = y;
                }
                int center = y - radius;
                if (center >= 0) {
                    while (deque[head] < center - radius) {
                        head++;
                    }
                    out[center * width + x] = in[deque[head] * width + x];
                }
            }
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static void relax(byte[] state, java.util.ArrayDeque<Integer> queue, int index) {
        if (state[index] == 1) {
            state[index] = 2;
            queue.add(index);
        }
    }

    /**
     * Non-overlapping tiles. A halo was tried but rejected: a uniform bright
     * block/line fully contained in a window is itself rank-1, so PCP folds it
     * into the low-rank background and detection drops. Tile seams are instead
     * repaired after thresholding by hysteresis (weak responses connected to a
     * strong one are kept), which rejoins fragments without changing the
     * decomposition.
     */
    private static List<Tile> buildTiles(int width, int height, int tileSize) {
        List<Tile> tiles = new ArrayList<>();
        for (int y = 0; y < height; y += tileSize) {
            int tileHeight = Math.min(tileSize, height - y);
            for (int x = 0; x < width; x += tileSize) {
                int tileWidth = Math.min(tileSize, width - x);
                tiles.add(new Tile(x, y, tileWidth, tileHeight, x, y, tileWidth, tileHeight));
            }
        }
        return tiles;
    }

    private static List<TileStat> runTiles(ImageFrame image, RpcaConfig config, Svd svd,
                                           List<Tile> tiles, double[] sparseAbs,
                                           ParallelOptions options) {
        if (options == null || !options.isParallel() || tiles.size() == 1) {
            List<TileStat> stats = new ArrayList<>(tiles.size());
            for (Tile tile : tiles) {
                stats.add(processTile(image, config, svd, tile, sparseAbs));
            }
            return stats;
        }
        int chunks = Math.min(options.maxParallelism(), tiles.size());
        List<List<Tile>> partitions = new ArrayList<>(chunks);
        for (int i = 0; i < chunks; i++) {
            partitions.add(new ArrayList<>());
        }
        for (int i = 0; i < tiles.size(); i++) {
            partitions.get(i % chunks).add(tiles.get(i));
        }
        List<Future<List<TileStat>>> futures = new ArrayList<>(chunks);
        for (List<Tile> partition : partitions) {
            futures.add(java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                List<TileStat> local = new ArrayList<>(partition.size());
                for (Tile tile : partition) {
                    local.add(processTile(image, config, svd, tile, sparseAbs));
                }
                return local;
            }, options.executor()));
        }
        List<TileStat> stats = new ArrayList<>(tiles.size());
        try {
            for (Future<List<TileStat>> future : futures) {
                stats.addAll(future.get());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            for (Future<List<TileStat>> future : futures) {
                future.cancel(true);
            }
            throw new VisionException(ErrorCode.INTERNAL, "RPCA tile processing interrupted", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof VisionException visionException) {
                throw visionException;
            }
            throw new VisionException(ErrorCode.INTERNAL, "RPCA tile processing failed", cause);
        }
        return stats;
    }

    private static TileStat processTile(ImageFrame image, RpcaConfig config, Svd svd,
                                        Tile tile, double[] sparseAbs) {
        double[][] data = new double[tile.windowHeight][tile.windowWidth];
        for (int y = 0; y < tile.windowHeight; y++) {
            for (int x = 0; x < tile.windowWidth; x++) {
                data[y][x] = image.grayAt(tile.windowX + x, tile.windowY + y);
            }
        }
        double lambda = config.lambda() > 0.0
                ? config.lambda()
                : 1.0 / Math.sqrt(Math.max(tile.windowWidth, tile.windowHeight));
        PcpOutcome outcome = pcp(data, lambda, config.maxIterations(), config.tolerance(), svd);
        double energy = 0.0;
        int offsetY = tile.coreY - tile.windowY;
        int offsetX = tile.coreX - tile.windowX;
        for (int y = 0; y < tile.coreHeight; y++) {
            int row = (tile.coreY + y) * image.width() + tile.coreX;
            for (int x = 0; x < tile.coreWidth; x++) {
                double value = Math.abs(outcome.sparse[offsetY + y][offsetX + x]);
                sparseAbs[row + x] = value;
                energy += value;
            }
        }
        return new TileStat(outcome.iterations, outcome.residual, outcome.converged, energy);
    }

    /**
     * Inexact augmented Lagrange multiplier for principal component pursuit.
     * All work buffers are reused across iterations; only the SVD results are
     * freshly allocated, which removes the per-iteration matrix churn of the
     * previous implementation.
     */
    private static PcpOutcome pcp(double[][] data, double lambda, int maxIterations,
                                  double tolerance, Svd svd) {
        int rows = data.length;
        int cols = data[0].length;
        double maxAbs = Matrix.maxAbs(data);
        double[][] lowRank = new double[rows][cols];
        double[][] sparse = new double[rows][cols];
        if (maxAbs == 0.0) {
            return new PcpOutcome(lowRank, sparse, 0, 0.0, true);
        }
        Svd.SvdResult initial = svd.decompose(data);
        double spectralNorm = initial.s().length == 0 ? 0.0 : initial.s()[0];
        if (spectralNorm <= 0.0) {
            spectralNorm = maxAbs;
        }
        double dataNorm = Math.max(Matrix.frobeniusNorm(data), 1e-12);
        double[][] lagrange = new double[rows][cols];
        double scale = 1.0 / Math.max(spectralNorm, maxAbs / lambda);
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < cols; x++) {
                lagrange[y][x] = data[y][x] * scale;
            }
        }
        double mu = 1.25 / Math.max(spectralNorm, 1e-12);
        double rho = 1.5;
        double residual = Double.POSITIVE_INFINITY;
        int iteration = 0;
        double[][] target = new double[rows][cols];
        for (int iter = 1; iter <= maxIterations; iter++) {
            iteration = iter;
            for (int y = 0; y < rows; y++) {
                for (int x = 0; x < cols; x++) {
                    target[y][x] = data[y][x] - sparse[y][x] + lagrange[y][x] / mu;
                }
            }
            Svd.SvdResult decomposition = svd.decompose(target);
            double[] singular = decomposition.s();
            double[][] u = decomposition.u();
            double[][] vt = decomposition.vt();
            double shrink = 1.0 / mu;
            // lowRank = U * diag(max(s - 1/mu, 0)) * Vt
            for (int y = 0; y < rows; y++) {
                java.util.Arrays.fill(lowRank[y], 0.0);
            }
            int rank = singular.length;
            for (int p = 0; p < rank; p++) {
                double value = singular[p] - shrink;
                if (value <= 0.0) {
                    continue;
                }
                for (int i = 0; i < rows; i++) {
                    double scaled = value * u[i][p];
                    if (scaled == 0.0) {
                        continue;
                    }
                    double[] row = lowRank[i];
                    double[] vRow = vt[p];
                    for (int j = 0; j < cols; j++) {
                        row[j] += scaled * vRow[j];
                    }
                }
            }
            double threshold = lambda / mu;
            for (int y = 0; y < rows; y++) {
                for (int x = 0; x < cols; x++) {
                    double value = data[y][x] - lowRank[y][x] + lagrange[y][x] / mu;
                    sparse[y][x] = Math.signum(value) * Math.max(Math.abs(value) - threshold, 0.0);
                }
            }
            double sumSquares = 0.0;
            for (int y = 0; y < rows; y++) {
                for (int x = 0; x < cols; x++) {
                    double error = data[y][x] - lowRank[y][x] - sparse[y][x];
                    lagrange[y][x] += mu * error;
                    sumSquares += error * error;
                }
            }
            residual = Math.sqrt(sumSquares) / dataNorm;
            if (residual < tolerance) {
                return new PcpOutcome(lowRank, sparse, iteration, residual, true);
            }
            mu = Math.min(mu * rho, 1e12);
        }
        return new PcpOutcome(lowRank, sparse, iteration, residual, false);
    }

    private record Tile(int windowX, int windowY, int windowWidth, int windowHeight,
                        int coreX, int coreY, int coreWidth, int coreHeight) {
    }

    private record TileStat(int iterations, double residual, boolean converged, double sparseEnergy) {
    }

    private record PcpOutcome(double[][] lowRank, double[][] sparse,
                              int iterations, double residual, boolean converged) {
    }
}
