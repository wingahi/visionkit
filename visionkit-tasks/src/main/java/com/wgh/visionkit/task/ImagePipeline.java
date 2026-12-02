package com.wgh.visionkit.task;

import com.wgh.visionkit.anomaly.RpcaDetector;
import com.wgh.visionkit.anomaly.RpcaResult;
import com.wgh.visionkit.api.BackendInfo;
import com.wgh.visionkit.api.Mask;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.events.Event;
import com.wgh.visionkit.events.EventEngine;
import com.wgh.visionkit.events.FrameObservation;
import com.wgh.visionkit.image.ConnectedComponents;
import com.wgh.visionkit.image.ImageOps;
import com.wgh.visionkit.image.Morphology;
import com.wgh.visionkit.layout.LayoutAnalyzer;
import com.wgh.visionkit.layout.LayoutInput;
import com.wgh.visionkit.layout.LayoutResult;
import com.wgh.visionkit.layout.PageLayout;
import com.wgh.visionkit.layout.Region;
import com.wgh.visionkit.layout.RegionType;
import com.wgh.visionkit.layout.TextBlock;
import com.wgh.visionkit.segmentation.Blob;
import com.wgh.visionkit.segmentation.SegmentationResult;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Single-image pipeline: saliency foreground, RPCA defects, optional layout. */
final class ImagePipeline {
    private static final int MAX_RPCA_PIXELS = 4_000_000;

    private ImagePipeline() {
    }

    static AnalysisResult analyze(com.wgh.visionkit.api.ImageFrame input, LayoutInput layoutInput,
                                  String kind, boolean runRpca, AnalysisOptions options,
                                  long startNanos, long heapBefore) {
        List<AnalysisWarning> warnings = new ArrayList<>();
        com.wgh.visionkit.api.ImageFrame frame = input.format()
                == com.wgh.visionkit.api.PixelFormat.GRAY8 ? input : ImageOps.gray(input);
        ParamDeriver.Params params = ParamDeriver.derive(frame, 0.0, options.overrides(), warnings);

        SegmentationResult segmentation = saliency(frame, params, warnings);
        RpcaResult rpca = null;
        long pixels = (long) frame.width() * frame.height();
        if (runRpca && pixels <= MAX_RPCA_PIXELS) {
            rpca = new RpcaDetector().detect(frame, params.rpca);
        } else if (runRpca) {
            warnings.add(AnalysisWarning.of("RPCA_SKIPPED",
                    "image has " + pixels + " px, above the " + MAX_RPCA_PIXELS
                            + " px defect-analysis budget"));
        }

        LayoutResult layout = null;
        if (layoutInput != null) {
            layout = new LayoutAnalyzer().analyze(layoutInput, params.layout);
            layout = reclassify(layout, layoutInput.textBlocks(), params.titleFontScale);
        } else if (kind.equals("image")) {
            warnings.add(AnalysisWarning.of("NO_TEXT_LAYER",
                    "still image has no text layer; layout analysis is skipped"));
        }

        EventEngine engine = new EventEngine(options.eventConfig());
        Double defectScore = rpca == null ? null : Double.valueOf(rpca.imageScore());
        FrameObservation observation = FrameObservation.builder(frame.frameId(),
                        frame.timestampNanos(), frame.width(), frame.height())
                .segmentation(segmentation)
                .layout(layoutInput)
                .defect(defectScore,
                        rpca == null ? List.of() : rpca.blobs(),
                        rpca == null ? null : rpca.defectMask())
                .build();
        List<Event> events = new ArrayList<>(engine.accept(observation));
        events.addAll(engine.finish());

        List<TaskEvidence> evidence = new ArrayList<>();
        addBlobEvidence(evidence, frame.frameId(), segmentation, params.minBlobArea,
                options.maxEvidence());
        if (rpca != null) {
            addDefectEvidence(evidence, frame.frameId(), rpca, options.maxEvidence());
        }
        if (layout != null) {
            addLayoutEvidence(evidence, layout, options.maxEvidence());
        }

        Map<String, Object> paramsUsed = params.asMap();
        paramsUsed.put("capability", "analyzeImage");
        paramsUsed.put("runRpca", rpca != null);
        paramsUsed.put("eventRules", engine.rules().size());

        Map<String, Object> artifacts = new LinkedHashMap<>();
        artifacts.put("segmentation", segmentation);
        if (rpca != null) {
            artifacts.put("rpca", rpca);
        }
        if (layout != null) {
            artifacts.put("layout", layout);
        }
        if (layoutInput != null) {
            artifacts.put("textBlocks", layoutInput.textBlocks());
        }

        long elapsed = (System.nanoTime() - startNanos) / 1_000_000L;
        long heapAfter = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
        AnalysisDiagnostics diagnostics = new AnalysisDiagnostics(1, 1, elapsed,
                Math.max(0, heapAfter - heapBefore), BackendInfo.pureJava().name(), false,
                Map.of("events", events.size(), "evidence", evidence.size(),
                        "blobs", segmentation.blobs().size(),
                        "defects", rpca == null ? 0 : rpca.blobs().size()));
        return new AnalysisResult(kind, events, evidence, paramsUsed, warnings, diagnostics,
                artifacts);
    }

    static SegmentationResult saliency(com.wgh.visionkit.api.ImageFrame frame,
                                       ParamDeriver.Params params,
                                       List<AnalysisWarning> warnings) {
        int width = frame.width();
        int height = frame.height();
        int radius = Math.max(3, Math.min(width, height) / 32);
        long[] integral = new long[(width + 1) * (height + 1)];
        for (int y = 0; y < height; y++) {
            long rowSum = 0;
            int row = y * width;
            for (int x = 0; x < width; x++) {
                rowSum += frame.grayAt(x, y);
                integral[(y + 1) * (width + 1) + (x + 1)] =
                        integral[y * (width + 1) + (x + 1)] + rowSum;
            }
        }
        double threshold = Math.max(18.0, params.noise * 4.0);
        Mask mask = new Mask(width, height);
        for (int y = 0; y < height; y++) {
            int y1 = Math.max(0, y - radius);
            int y2 = Math.min(height, y + radius + 1);
            for (int x = 0; x < width; x++) {
                int x1 = Math.max(0, x - radius);
                int x2 = Math.min(width, x + radius + 1);
                long sum = integral[y2 * (width + 1) + x2]
                        - integral[y1 * (width + 1) + x2]
                        - integral[y2 * (width + 1) + x1]
                        + integral[y1 * (width + 1) + x1];
                double mean = sum / (double) ((y2 - y1) * (x2 - x1));
                if (Math.abs(frame.grayAt(x, y) - mean) > threshold) {
                    mask.set(x, y, true);
                }
            }
        }
        mask = Morphology.open(mask, 1);
        List<Blob> blobs = ConnectedComponents.label(mask, params.minBlobArea, 4096);
        float coverage = mask.count() / (float) (width * height);
        if (coverage > 0.75f) {
            warnings.add(AnalysisWarning.of("SALIENCY_SATURATED",
                    String.format("saliency covers %.0f%% of the image; object extraction is unreliable",
                            coverage * 100)));
        }
        return new SegmentationResult(mask, blobs, coverage, BackendInfo.pureJava());
    }

    static LayoutResult reclassify(LayoutResult layout, List<TextBlock> blocks, double scale) {
        List<Float> sizes = new ArrayList<>();
        for (TextBlock block : blocks) {
            if (block.fontSize() > 0f) {
                sizes.add(block.fontSize());
            }
        }
        if (sizes.isEmpty()) {
            return layout;
        }
        sizes.sort(Float::compare);
        float median = sizes.get(sizes.size() / 2);
        List<PageLayout> pages = new ArrayList<>();
        for (PageLayout page : layout.pages()) {
            List<Region> regions = new ArrayList<>();
            for (Region region : page.regions()) {
                float maxFont = 0f;
                for (TextBlock block : blocks) {
                    if (region.bbox().contains(block.bbox().center().x(),
                            block.bbox().center().y())) {
                        maxFont = Math.max(maxFont, block.fontSize());
                    }
                }
                RegionType type = region.type();
                if (maxFont > 0f) {
                    if (maxFont >= scale * median) {
                        type = RegionType.TITLE;
                    } else if (type == RegionType.TITLE) {
                        type = RegionType.PARAGRAPH;
                    }
                }
                regions.add(new Region(region.regionId(), region.bbox(), type,
                        region.confidence()));
            }
            pages.add(new PageLayout(page.pageNo(), regions, page.readingOrder(), page.tables()));
        }
        return new LayoutResult(pages, layout.warnings());
    }

    private static void addBlobEvidence(List<TaskEvidence> evidence, long frameId,
                                        SegmentationResult segmentation, int minBlobArea,
                                        int limit) {
        for (Blob blob : segmentation.blobs()) {
            if (evidence.size() >= limit) {
                return;
            }
            evidence.add(new TaskEvidence(frameId, 0L, "foreground-blob", blob.bbox(), null,
                    Map.of("area", blob.area(), "cx", blob.centroid().x(),
                            "cy", blob.centroid().y())));
        }
    }

    private static void addDefectEvidence(List<TaskEvidence> evidence, long frameId,
                                          RpcaResult rpca, int limit) {
        for (Blob blob : rpca.blobs()) {
            if (evidence.size() >= limit) {
                return;
            }
            evidence.add(new TaskEvidence(frameId, 0L, "rpca-defect", blob.bbox(),
                    rpca.defectMask(), Map.of("area", blob.area(),
                            "imageScore", rpca.imageScore(),
                            "sparseEnergy", rpca.sparseEnergy())));
        }
    }

    private static void addLayoutEvidence(List<TaskEvidence> evidence, LayoutResult layout,
                                          int limit) {
        for (PageLayout page : layout.pages()) {
            for (Region region : page.regions()) {
                if (evidence.size() >= limit) {
                    return;
                }
                evidence.add(new TaskEvidence(page.pageNo(), 0L, "layout-region",
                        region.bbox(), null, Map.of("page", page.pageNo(),
                                "type", region.type().name(),
                                "confidence", region.confidence())));
            }
        }
    }

    static Rect unionRect(Rect first, Rect second) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        return new Rect(Math.min(first.x1(), second.x1()), Math.min(first.y1(), second.y1()),
                Math.max(first.x2(), second.x2()), Math.max(first.y2(), second.y2()));
    }
}
