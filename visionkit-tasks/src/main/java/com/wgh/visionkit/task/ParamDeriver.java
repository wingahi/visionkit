package com.wgh.visionkit.task;

import com.wgh.visionkit.anomaly.RpcaConfig;
import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.LinearAlgebraBackend;
import com.wgh.visionkit.layout.LayoutConfig;
import com.wgh.visionkit.layout.ReadingOrderMode;
import com.wgh.visionkit.layout.TextBlock;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Derives algorithm parameters from the input itself.
 *
 * <p>Rules (all clamped and reported in {@code paramsUsed}):</p>
 * <ul>
 *   <li>tile size from the short side divided by 8, rounded to a multiple of 8
 *       and clamped to 16..64;</li>
 *   <li>minimum blob area from {@code width*height*1e-5}, at least 8 px;</li>
 *   <li>background variance threshold from the measured pixel noise
 *       ({@code 4*noise+8}, clamped to 8..64);</li>
 *   <li>learning rate inversely proportional to noise, clamped to 0.002..0.05;</li>
 *   <li>track max-age from frame rate (one second), clamped to 10..90 frames;</li>
 *   <li>flow window from the short side / 24, odd, clamped to 15..31;</li>
 *   <li>layout gap from the short side * 1%, clamped to 4..24;</li>
 *   <li>title font scale from the median font size (1.3x), clamped to 1.15..1.8.</li>
 * </ul>
 */
final class ParamDeriver {
    private ParamDeriver() {
    }

    static final class Params {
        final int width;
        final int height;
        final double fps;
        final double noise;
        final double meanGray;
        final int tileSize;
        final float varThreshold;
        final float learningRate;
        final int minBlobArea;
        final int maxAge;
        final float iouThreshold;
        final int flowWindow;
        final RpcaConfig rpca;
        final LayoutConfig layout;
        final double titleFontScale;
        final double defectScoreThreshold;

        private Params(int width, int height, double fps, double noise, double meanGray,
                       int tileSize, float varThreshold, float learningRate, int minBlobArea,
                       int maxAge, float iouThreshold, int flowWindow, RpcaConfig rpca,
                       LayoutConfig layout, double titleFontScale, double defectScoreThreshold) {
            this.width = width;
            this.height = height;
            this.fps = fps;
            this.noise = noise;
            this.meanGray = meanGray;
            this.tileSize = tileSize;
            this.varThreshold = varThreshold;
            this.learningRate = learningRate;
            this.minBlobArea = minBlobArea;
            this.maxAge = maxAge;
            this.iouThreshold = iouThreshold;
            this.flowWindow = flowWindow;
            this.rpca = rpca;
            this.layout = layout;
            this.titleFontScale = titleFontScale;
            this.defectScoreThreshold = defectScoreThreshold;
        }

        Map<String, Object> asMap() {
            Map<String, Object> values = new LinkedHashMap<>();
            values.put("width", width);
            values.put("height", height);
            values.put("fps", fps);
            values.put("noiseSigma", round(noise));
            values.put("meanGray", round(meanGray));
            values.put("tileSize", tileSize);
            values.put("varThreshold", varThreshold);
            values.put("learningRate", learningRate);
            values.put("minBlobArea", minBlobArea);
            values.put("maxAge", maxAge);
            values.put("iouThreshold", iouThreshold);
            values.put("flowWindow", flowWindow);
            values.put("rpcaThreshold", rpca.threshold());
            values.put("rpcaMaxIterations", rpca.maxIterations());
            values.put("defectScoreThreshold", defectScoreThreshold);
            values.put("layoutMinRegionArea", layout.minRegionArea());
            values.put("layoutGap", layout.xyCutMinGap());
            values.put("titleFontScale", round(titleFontScale));
            return values;
        }

        private static double round(double value) {
            return Math.round(value * 1000.0) / 1000.0;
        }
    }

    static Params derive(ImageFrame image, double fps, ParamOverrides overrides,
                         List<AnalysisWarning> warnings) {
        int width = image.width();
        int height = image.height();
        double noise = estimateNoise(image);
        double meanGray = meanGray(image);
        int shortSide = Math.min(width, height);

        int tileSize = overrides.tileSize() != null ? overrides.tileSize()
                : clamp(roundTo8(shortSide / 8), 16, 64);
        int minBlobArea = overrides.minBlobArea() != null
                ? overrides.minBlobArea().intValue()
                : Math.max(8, (int) Math.round(width * (double) height * 1e-5));
        float varThreshold = overrides.varThreshold() != null
                ? overrides.varThreshold().floatValue()
                : (float) clamp(4.0 * noise + 8.0, 8.0, 64.0);
        float learningRate = overrides.learningRate() != null
                ? overrides.learningRate().floatValue()
                : (float) clamp(0.02 / (1.0 + noise / 8.0), 0.002, 0.05);
        int maxAge = overrides.maxAge() != null ? overrides.maxAge()
                : clamp((int) Math.round(fps <= 0 ? 25 : fps), 10, 90);
        float iouThreshold = overrides.iouThreshold() != null
                ? overrides.iouThreshold().floatValue() : 0.3f;
        int flowWindow = overrides.flowWindow() != null ? overrides.flowWindow()
                : oddClamp(shortSide / 24, 15, 31);

        double rpcaThreshold = overrides.rpcaThreshold() != null
                ? overrides.rpcaThreshold()
                : clamp(4.0 * noise + 10.0, 10.0, 60.0);
        RpcaConfig rpca = new RpcaConfig(tileSize, -1.0,
                overrides.rpcaMaxIterations() != null ? overrides.rpcaMaxIterations() : 200,
                overrides.rpcaTolerance() != null ? overrides.rpcaTolerance() : 1e-7,
                rpcaThreshold, minBlobArea, LinearAlgebraBackend.PURE_JAVA);

        float minRegionArea = overrides.minRegionArea() != null
                ? overrides.minRegionArea().floatValue()
                : (float) Math.max(1.0, width * (double) height * 1e-5);
        float layoutGap = overrides.layoutGap() != null
                ? overrides.layoutGap().floatValue()
                : (float) clamp(shortSide * 0.01, 4.0, 24.0);
        LayoutConfig layout = new LayoutConfig(minRegionArea, layoutGap,
                ReadingOrderMode.XY_CUT, true, 4096);
        double titleFontScale = overrides.titleFontScale() != null
                ? overrides.titleFontScale() : 1.3;
        double defectThreshold = overrides.defectScoreThreshold() != null
                ? overrides.defectScoreThreshold() : 0.002;

        if (noise > 20.0) {
            warnings.add(AnalysisWarning.of("HIGH_NOISE",
                    String.format("estimated pixel noise %.1f is high; thresholds were raised", noise)));
        }
        if (shortSide < 120) {
            warnings.add(AnalysisWarning.of("LOW_RESOLUTION",
                    "short side " + shortSide + " px; tile and blob minima were clamped"));
        }
        return new Params(width, height, fps, noise, meanGray, tileSize, varThreshold,
                learningRate, minBlobArea, maxAge, iouThreshold, flowWindow, rpca, layout,
                titleFontScale, defectThreshold);
    }

    static Params deriveTextLayout(int width, int height, List<TextBlock> blocks,
                                   ParamOverrides overrides, List<AnalysisWarning> warnings) {
        double median = medianFontSize(blocks);
        double titleScale;
        if (overrides.titleFontScale() != null) {
            titleScale = overrides.titleFontScale();
        } else if (median > 0) {
            titleScale = clamp(median * 1.3, 1.15, 1.8);
        } else {
            titleScale = 1.3;
            warnings.add(AnalysisWarning.of("TEXT_FONT_SIZE_UNKNOWN",
                    "plain text carries no font sizes; title scale defaults to 1.3"));
        }
        int shortSide = Math.min(width, height);
        int tileSize = overrides.tileSize() != null ? overrides.tileSize()
                : clamp(roundTo8(shortSide / 8), 16, 64);
        int minBlobArea = overrides.minBlobArea() != null
                ? overrides.minBlobArea().intValue()
                : Math.max(4, (int) Math.round(width * (double) height * 1e-5));
        float minRegionArea = overrides.minRegionArea() != null
                ? overrides.minRegionArea().floatValue() : 1f;
        float layoutGap = overrides.layoutGap() != null
                ? overrides.layoutGap().floatValue()
                : (float) clamp(shortSide * 0.005, 3.0, 16.0);
        LayoutConfig layout = new LayoutConfig(minRegionArea, layoutGap,
                ReadingOrderMode.XY_CUT, false, 4096);
        RpcaConfig rpca = new RpcaConfig(tileSize, -1.0, 200, 1e-7, 10.0,
                minBlobArea, LinearAlgebraBackend.PURE_JAVA);
        return new Params(width, height, 0, 0, 0, tileSize, 16f, 0.01f, minBlobArea,
                30, 0.3f, 15, rpca, layout, titleScale, 0.002);
    }

    static double estimateNoise(ImageFrame image) {
        long sum = 0;
        int count = 0;
        for (int y = 1; y < image.height() - 1; y += 2) {
            for (int x = 1; x < image.width() - 1; x += 2) {
                int center = image.grayAt(x, y);
                int mean = (image.grayAt(x - 1, y) + image.grayAt(x + 1, y)
                        + image.grayAt(x, y - 1) + image.grayAt(x, y + 1) + center) / 5;
                sum += Math.abs(center - mean);
                count++;
            }
        }
        return count == 0 ? 0.0 : sum / (double) count;
    }

    static double meanGray(ImageFrame image) {
        long sum = 0;
        int count = 0;
        for (int y = 0; y < image.height(); y += 2) {
            for (int x = 0; x < image.width(); x += 2) {
                sum += image.grayAt(x, y);
                count++;
            }
        }
        return count == 0 ? 0.0 : sum / (double) count;
    }

    private static double medianFontSize(List<TextBlock> blocks) {
        List<Float> sizes = new ArrayList<>();
        for (TextBlock block : blocks) {
            if (block.fontSize() > 0f) {
                sizes.add(block.fontSize());
            }
        }
        if (sizes.isEmpty()) {
            return 0.0;
        }
        sizes.sort(Float::compare);
        return sizes.get(sizes.size() / 2);
    }

    private static int roundTo8(int value) {
        return Math.max(8, Math.round(value / 8f) * 8);
    }

    private static int oddClamp(int value, int min, int max) {
        int clamped = clamp(value, min, max);
        return clamped % 2 == 0 ? clamped - 1 : clamped;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
