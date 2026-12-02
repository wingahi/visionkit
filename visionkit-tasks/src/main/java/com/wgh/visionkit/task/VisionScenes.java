package com.wgh.visionkit.task;

import com.wgh.visionkit.anomaly.RpcaResult;
import com.wgh.visionkit.api.ErrorCode;
import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.api.VisionException;
import com.wgh.visionkit.events.CrossLine;
import com.wgh.visionkit.events.Event;
import com.wgh.visionkit.events.EventConfig;
import com.wgh.visionkit.events.EventType;
import com.wgh.visionkit.events.Zone;
import com.wgh.visionkit.layout.LayoutResult;
import com.wgh.visionkit.layout.PageLayout;
import com.wgh.visionkit.layout.Region;
import com.wgh.visionkit.media.MediaInputs;
import com.wgh.visionkit.media.MediaType;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Scene-level facade: one method per validated real-world use case.
 *
 * <p>Every method only needs the input (file, stream or text). Algorithm
 * parameters come from {@link VisionAnalyzer}; business geometry (zones,
 * crossing lines, occupancy regions) is optional in {@link SceneOptions} and its
 * absence is reported explicitly instead of being invented. Each call returns a
 * {@link SceneResult} with a business conclusion, the underlying events and
 * evidence, {@code paramsUsed}, warnings, diagnostics and a written statement of
 * the scene's limitations and upstream requirements.</p>
 *
 * <p>Instances are stateless and thread-safe; each call creates its own
 * analyzer and algorithm instances.</p>
 */
public final class VisionScenes {

    private final VisionAnalyzer analyzer;

    public VisionScenes() {
        this(new VisionAnalyzer());
    }

    public VisionScenes(VisionAnalyzer analyzer) {
        this.analyzer = analyzer == null ? new VisionAnalyzer() : analyzer;
    }

    // ------------------------------------------------------ fixed cameras

    /**
     * General fixed-camera monitoring: foreground, tracks, camera-health signals,
     * loitering/crowd/zone events and change points in one pass.
     */
    public SceneResult fixedCameraMonitoring(Path video, SceneOptions options) {
        SceneOptions opts = options == null ? SceneOptions.defaults() : options;
        AnalysisResult result = analyzer.analyzeVideo(video, tunedOptions(opts));
        List<Event> events = result.events();
        Map<String, Object> conclusions = new LinkedHashMap<>();
        conclusions.put("eventCount", events.size());
        conclusions.put("eventCounts", counts(events));
        conclusions.put("alerts", summaries(events, 20));
        conclusions.put("peakTracks", result.diagnostics().details().get("maxTracks"));
        conclusions.put("changePoints", result.diagnostics().details().get("changePoints"));
        conclusions.put("cameraIncidents", filter(events, EnumSet.of(
                EventType.CAMERA_OBSCURED, EventType.CAMERA_SHIFT, EventType.CAMERA_SHAKE,
                EventType.SCENE_CHANGE, EventType.NO_DETECTION)).size());
        conclusions.put("framesProcessed", result.diagnostics().framesProcessed());

        return finish("fixedCameraMonitoring", result, events, conclusions, List.of(),
                List.of("fixed-camera foreground segmentation (MOG2)", "multi-object tracking",
                        "optical flow", "event rules (zones/lines/motion/camera)",
                        "change-point detection"),
                List.of("fixed camera; no detector required (tracks come from foreground blobs)",
                        "no external algorithm configuration required"),
                List.of(
                        "No object detector: people and vehicles are foreground blobs, so heavy "
                                + "occlusion undercounts targets and splits tracks",
                        "Thresholds are derived from noise, resolution and frame rate; check "
                                + "paramsUsed before trusting counts",
                        "Event rules are geometric/temporal heuristics, not learned classifiers",
                        "No identity: track ids are local and may be reassigned after occlusion"),
                opts, false);
    }

    public SceneResult fixedCameraMonitoring(InputStream stream, String name,
                                             SceneOptions options) {
        Path temp = spool(stream, name);
        try {
            return fixedCameraMonitoring(temp, options);
        } finally {
            deleteQuietly(temp);
        }
    }

    /**
     * Area safety: intrusion into caller ROIs, loitering/dwell, crowding and
     * wrong-way motion.
     */
    public SceneResult zoneSafety(Path video, SceneOptions options) {
        SceneOptions opts = options == null ? SceneOptions.defaults() : options;
        AnalysisOptions tuned = tunedOptions(opts);
        EventConfig effective = tuned.eventConfig();
        AnalysisResult result = analyzer.analyzeVideo(video, tuned);
        List<AnalysisWarning> extra = new ArrayList<>();
        boolean missingZones = opts.zones().isEmpty();
        if (missingZones) {
            extra.add(AnalysisWarning.of("NO_INTRUSION_ZONES",
                    "no zones supplied; intrusion cannot fire and only loitering/crowd/wrong-way "
                            + "events are meaningful"));
        }
        Set<EventType> relevant = EnumSet.of(EventType.INTRUSION, EventType.LOITERING,
                EventType.CROWD_GATHERING, EventType.WRONG_WAY, EventType.DIRECTION_CHANGE,
                EventType.FOLLOWING);
        List<Event> events = filter(result.events(), relevant);
        Map<String, Object> conclusions = new LinkedHashMap<>();
        conclusions.put("zones", zoneIds(opts.zones()));
        conclusions.put("intrusionZonesConfigured", !missingZones);
        conclusions.put("eventCounts", counts(events));
        conclusions.put("incidents", summaries(events, 20));
        conclusions.put("dwellFrames", effective.dwellFrames());
        conclusions.put("dwellRadiusPx", effective.dwellRadius());
        conclusions.put("crowdMinCount", effective.crowdMinCount());

        return finish("zoneSafety", result, events, conclusions, extra,
                List.of("multi-object tracking", "foreground segmentation",
                        "event rules (intrusion/loitering/crowd/direction/following)",
                        "optical flow"),
                List.of("caller-supplied ROI zones in SceneOptions.zones()",
                        "fixed camera; perspective foreshortening is not compensated"),
                List.of(
                        "Without zones only loitering/crowd/wrong-way fire; intrusion needs ROI",
                        "Dwell radius is in pixels: a wide-angle view makes distant people look "
                                + "stationary for longer",
                        "Crowd counting is track-count based; occlusion under-counts",
                        "Wrong-way needs a configured allowed direction; camera pan inverts it"),
                opts, missingZones);
    }

    public SceneResult zoneSafety(InputStream stream, String name, SceneOptions options) {
        Path temp = spool(stream, name);
        try {
            return zoneSafety(temp, options);
        } finally {
            deleteQuietly(temp);
        }
    }

    /**
     * Footfall and region occupancy: entry/exit counts on caller lines, peak
     * concurrent count and occupied/vacant regions.
     */
    public SceneResult footfallAndOccupancy(Path video, SceneOptions options) {
        SceneOptions opts = options == null ? SceneOptions.defaults() : options;
        AnalysisResult result = analyzer.analyzeVideo(video, tunedOptions(opts));
        List<AnalysisWarning> extra = new ArrayList<>();
        boolean missingLines = opts.lines().isEmpty();
        if (missingLines) {
            extra.add(AnalysisWarning.of("NO_CROSS_LINES",
                    "no crossing lines supplied; entry/exit counts are unavailable, only the "
                            + "peak concurrent count is reported"));
        }
        boolean missingRegions = opts.occupancyRegions().isEmpty() && opts.zones().isEmpty();
        if (missingRegions) {
            extra.add(AnalysisWarning.of("NO_OCCUPANCY_REGIONS",
                    "no occupancy regions supplied; occupied/vacant events are unavailable"));
        }
        Set<EventType> relevant = EnumSet.of(EventType.ENTRY, EventType.EXIT, EventType.PEAK_COUNT,
                EventType.REGION_OCCUPIED, EventType.REGION_VACANT);
        List<Event> events = filter(result.events(), relevant);
        Map<String, Object> conclusions = new LinkedHashMap<>();
        conclusions.put("lines", lineIds(opts.lines()));
        conclusions.put("lineCounts", lineCounts(events));
        conclusions.put("peakCount", peakCount(events));
        conclusions.put("entryEvents", countType(events, EventType.ENTRY));
        conclusions.put("exitEvents", countType(events, EventType.EXIT));
        conclusions.put("occupancyByRegion", occupancy(events));
        conclusions.put("framesProcessed", result.diagnostics().framesProcessed());

        return finish("footfallAndOccupancy", result, events, conclusions, extra,
                List.of("multi-object tracking", "line-crossing counting",
                        "foreground occupancy", "peak concurrent count"),
                List.of("caller-supplied CrossLine for entry/exit",
                        "optional occupancy regions; zones are used when regions are absent"),
                List.of(
                        "Entry/exit without a line is not reported; no line is invented",
                        "Crossing counts are only as accurate as the tracker; centre jitter near "
                                + "the line can double-count without hysteresis",
                        "Peak count misses occluded people and can count brief false blobs",
                        "Occupancy uses raw foreground coverage: shadows and lighting raise it"),
                opts, missingLines || missingRegions);
    }

    public SceneResult footfallAndOccupancy(InputStream stream, String name,
                                            SceneOptions options) {
        Path temp = spool(stream, name);
        try {
            return footfallAndOccupancy(temp, options);
        } finally {
            deleteQuietly(temp);
        }
    }

    /**
     * Camera health: obstruction, shift, shake, scene change and long no-detection
     * stretches. This is the prerequisite check before trusting any other scene.
     */
    public SceneResult cameraHealth(Path video, SceneOptions options) {
        SceneOptions opts = options == null ? SceneOptions.defaults() : options;
        AnalysisResult result = analyzer.analyzeVideo(video, tunedOptions(opts));
        Set<EventType> relevant = EnumSet.of(EventType.CAMERA_OBSCURED, EventType.CAMERA_SHIFT,
                EventType.CAMERA_SHAKE, EventType.SCENE_CHANGE, EventType.NO_DETECTION);
        List<Event> events = filter(result.events(), relevant);
        Map<String, Object> conclusions = new LinkedHashMap<>();
        int faults = countType(events, EventType.CAMERA_OBSCURED)
                + countType(events, EventType.CAMERA_SHIFT)
                + countType(events, EventType.CAMERA_SHAKE);
        conclusions.put("healthy", faults == 0);
        conclusions.put("cameraFaults", faults);
        conclusions.put("sceneChanges", countType(events, EventType.SCENE_CHANGE));
        conclusions.put("noDetectionStretches", countType(events, EventType.NO_DETECTION));
        conclusions.put("eventCounts", counts(events));
        conclusions.put("incidents", summaries(events, 20));
        conclusions.put("framesProcessed", result.diagnostics().framesProcessed());

        return finish("cameraHealth", result, events, conclusions, List.of(),
                List.of("foreground segmentation", "optical flow", "camera event rules"),
                List.of("fixed camera video; no detector required"),
                List.of(
                        "Obstruction is inferred from foreground coverage: a large object close to "
                                + "the lens produces the same signature",
                        "Shift/shake use global flow; when a large moving object dominates the "
                                + "feature points (featureless background), the inlier test "
                                + "cannot separate it from camera motion",
                        "A dark but unobstructed night scene is reported as NO_DETECTION, not as a "
                                + "camera fault",
                        "Defocus and exposure faults are not modelled by this component"),
                opts, false);
    }

    public SceneResult cameraHealth(InputStream stream, String name, SceneOptions options) {
        Path temp = spool(stream, name);
        try {
            return cameraHealth(temp, options);
        } finally {
            deleteQuietly(temp);
        }
    }

    // ---------------------------------------------------------- still frames

    /**
     * Surface defect inspection on a still frame: RPCA low-rank/sparse split and
     * defect blobs. Works for a fixed view of a plain surface; textured surfaces
     * need material-specific tuning.
     */
    public SceneResult inspectSurface(Path image, SceneOptions options) {
        SceneOptions opts = options == null ? SceneOptions.defaults() : options;
        MediaType type = MediaInputs.detectType(image);
        if (type == MediaType.VIDEO) {
            return SceneResult.unsupported("surfaceDefect",
                    "surface inspection runs on a still frame aligned with a clean reference; "
                            + "extract frames from the video first",
                    List.of("RPCA sparse/low-rank decomposition", "defect blob extraction"),
                    List.of("single still frame"));
        }
        if (type != MediaType.IMAGE) {
            return SceneResult.unsupported("surfaceDefect",
                    "input is " + type + "; surface inspection needs a raster image",
                    List.of("RPCA sparse/low-rank decomposition", "defect blob extraction"),
                    List.of("single still frame"));
        }
        AnalysisResult result = analyzer.analyzeImage(image, opts.analysis());
        RpcaResult rpca = result.artifact("rpca", RpcaResult.class);
        List<AnalysisWarning> extra = new ArrayList<>();
        if (rpca == null) {
            extra.add(AnalysisWarning.of("RPCA_UNAVAILABLE",
                    "defect analysis did not run; the image may exceed the pixel budget"));
        }
        Map<String, Object> conclusions = new LinkedHashMap<>();
        conclusions.put("defectScore", rpca == null ? null : rpca.imageScore());
        conclusions.put("defectCount", rpca == null ? 0 : rpca.blobs().size());
        conclusions.put("sparseEnergy", rpca == null ? null : rpca.sparseEnergy());
        List<Rect> regions = new ArrayList<>();
        if (rpca != null) {
            for (com.wgh.visionkit.segmentation.Blob blob : rpca.blobs()) {
                regions.add(blob.bbox());
            }
        }
        conclusions.put("defectRegions", regions);
        conclusions.put("defectThreshold", result.paramsUsed().get("rpcaThreshold"));
        conclusions.put("verdict", rpca != null && !rpca.blobs().isEmpty() ? "DEFECT_CANDIDATE"
                : rpca == null ? "NOT_ANALYSED" : "NO_DEFECT_DETECTED");

        return finish("surfaceDefect", result, result.events(), conclusions, extra,
                List.of("RPCA low-rank/sparse decomposition", "connected-component defect blobs"),
                List.of("still frame of a fixed view; a clean reference or uniform background",
                        "material-specific defect threshold via ParamOverrides.defect()"),
                List.of(
                        "Still image only; video needs frame extraction and temporal modelling",
                        "Textured, printed or low-contrast surfaces produce sparse noise and "
                                + "false defects; thresholds are material-specific",
                        "RPCA assumes a globally low-rank background: curved or strongly shaded "
                                + "surfaces break that assumption",
                        "This flags appearance outliers; it cannot name the defect type"),
                opts, rpca == null);
    }

    public SceneResult inspectSurface(InputStream stream, String name, SceneOptions options) {
        Path temp = spool(stream, name);
        try {
            return inspectSurface(temp, options);
        } finally {
            deleteQuietly(temp);
        }
    }

    /**
     * Document layout structuring: region segmentation, reading order, table grid
     * and title classification. PDFs use their text layer; a photo of a form has
     * no text layer and degrades to foreground blobs.
     */
    public SceneResult structureDocument(Path file, SceneOptions options) {
        SceneOptions opts = options == null ? SceneOptions.defaults() : options;
        MediaType type = MediaInputs.detectType(file);
        if (type == MediaType.VIDEO || type == MediaType.TEXT) {
            return SceneResult.unsupported("documentLayout",
                    "input is " + type + "; document layout needs a PDF or a page image",
                    List.of("PDF text layer", "layout regions", "reading order", "table grid"),
                    List.of("PDF with a text layer, or a page image"));
        }
        AnalysisResult result = analyzer.analyzeImage(file, opts.analysis());
        LayoutResult layout = result.artifact("layout", LayoutResult.class);
        List<AnalysisWarning> extra = new ArrayList<>();
        boolean noTextLayer = layout == null;
        if (noTextLayer) {
            extra.add(AnalysisWarning.of("NO_TEXT_LAYER",
                    "no text layer in the input; layout/reading order/tables need a PDF text "
                            + "layer, only foreground blobs are available"));
        }
        Map<String, Object> conclusions = new LinkedHashMap<>();
        conclusions.put("textLayer", !noTextLayer);
        conclusions.put("pages", layout == null ? 0 : layout.pages().size());
        conclusions.put("regions", layout == null ? 0 : regionCount(layout));
        conclusions.put("regionsByType", regionTypes(layout));
        conclusions.put("tables", layout == null ? 0 : tableCount(layout));
        conclusions.put("readingOrder", readingOrder(layout));
        conclusions.put("blocks", result.paramsUsed().get("blocks"));

        return finish("documentLayout", result, result.events(), conclusions, extra,
                List.of("PDFBox text layer", "layout geometry", "reading-order sorting",
                        "table grid detection", "font-size based title classification"),
                List.of("PDF text layer, or a page image",
                        "for scans/photos external OCR text blocks must be supplied (not included)"),
                List.of(
                        "A photo or scan without OCR has no text layer; only blob regions are "
                                + "returned, not words or fields",
                        "Table grid detection is geometric: merged cells, borderless tables and "
                                + "skewed scans degrade it",
                        "Title/paragraph types come from font-size statistics, not semantics",
                        "No key-value field extraction and no form-template matching"),
                opts, noTextLayer);
    }

    public SceneResult structureDocument(InputStream stream, String name, SceneOptions options) {
        Path temp = spool(stream, name);
        try {
            return structureDocument(temp, options);
        } finally {
            deleteQuietly(temp);
        }
    }

    /**
     * Text structuring: paragraph splitting, synthetic layout pages and region
     * typing for long plain text or PDF text layers.
     */
    public SceneResult structureText(String text, SceneOptions options) {
        SceneOptions opts = options == null ? SceneOptions.defaults() : options;
        AnalysisResult result = analyzer.analyzeText(text, opts.analysis());
        LayoutResult layout = result.artifact("layout", LayoutResult.class);
        Map<String, Object> conclusions = new LinkedHashMap<>();
        @SuppressWarnings("unchecked")
        List<String> paragraphs = (List<String>) result.artifacts()
                .getOrDefault("textParagraphs", List.of());
        conclusions.put("paragraphs", paragraphs.size());
        conclusions.put("pages", layout == null ? 0 : layout.pages().size());
        conclusions.put("chars", result.paramsUsed().get("chars"));
        conclusions.put("regionsByType", regionTypes(layout));
        conclusions.put("empty", result.warnings().stream()
                .anyMatch(w -> w.code().equals("EMPTY_TEXT")));

        return finish("textStructure", result, result.events(), conclusions, List.of(),
                List.of("paragraph splitting", "synthetic layout geometry",
                        "region type heuristics"),
                List.of("plain text, or a PDF with an extractable text layer"),
                List.of(
                        "Plain text has no measured font sizes; layout geometry and title "
                                + "classification are synthetic",
                        "No OCR and no semantic field extraction; only structure is returned",
                        "Paragraph splitting uses blank lines and sentence punctuation"),
                opts, false);
    }

    public SceneResult structureText(Path file, SceneOptions options) {
        SceneOptions opts = options == null ? SceneOptions.defaults() : options;
        AnalysisResult result = analyzer.analyzeText(file, opts.analysis());
        LayoutResult layout = result.artifact("layout", LayoutResult.class);
        Map<String, Object> conclusions = new LinkedHashMap<>();
        conclusions.put("pages", layout == null ? 0 : layout.pages().size());
        conclusions.put("regionsByType", regionTypes(layout));
        conclusions.put("blocks", result.paramsUsed().get("blocks"));
        return finish("textStructure", result, result.events(), conclusions, List.of(),
                List.of("PDF/text paragraph splitting", "layout geometry",
                        "region type heuristics"),
                List.of("plain text or PDF with a text layer"),
                List.of("Plain text has no measured font sizes; layout is synthetic",
                        "No OCR: an image-only PDF yields no text blocks"),
                opts, false);
    }

    public SceneResult structureText(InputStream stream, String name, SceneOptions options) {
        Path temp = spool(stream, name);
        try {
            return structureText(temp, options);
        } finally {
            deleteQuietly(temp);
        }
    }

    // ------------------------------------------------------- appearance work

    /**
     * Candidate grouping of similar-looking objects inside one input. This is
     * appearance clustering, never identity.
     */
    public SceneResult groupSimilarObjects(Path file, SceneOptions options) {
        SceneOptions opts = options == null ? SceneOptions.defaults() : options;
        MediaType type = MediaInputs.detectType(file);
        ReIdResult reid;
        if (type == MediaType.VIDEO) {
            reid = analyzer.reidentifyVideo(file, opts.analysis());
        } else if (type == MediaType.IMAGE) {
            reid = analyzer.reidentifyImage(file, opts.analysis());
        } else {
            return SceneResult.unsupported("similarObjectGrouping",
                    "input is " + type + "; grouping needs an image or a video",
                    List.of("saliency object extraction", "colour/texture/shape descriptors",
                            "similarity clustering"),
                    List.of("image or video; a detector improves object quality but is not required"));
        }
        List<Map<String, Object>> groups = new ArrayList<>();
        int multi = 0;
        for (ReIdResult.Group group : reid.groups()) {
            if (group.objectIds().size() > 1) {
                multi++;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("groupId", group.groupId());
            item.put("objectIds", group.objectIds());
            item.put("meanSimilarity", group.meanSimilarity());
            item.put("minSimilarity", group.minSimilarity());
            item.put("pairCount", group.pairCount());
            groups.add(item);
        }
        Map<String, Object> conclusions = new LinkedHashMap<>();
        conclusions.put("objectCount", reid.objects().size());
        conclusions.put("groupCount", reid.groups().size());
        conclusions.put("multiObjectGroups", multi);
        conclusions.put("groups", groups);
        conclusions.put("caveat", ReIdResult.CAVEAT);

        AnalysisResult asAnalysis = new AnalysisResult(reid.kind(), List.of(), List.of(),
                reid.paramsUsed(), reid.warnings(), reid.diagnostics(), Map.of());
        boolean empty = reid.objects().isEmpty();
        return finish("similarObjectGrouping", asAnalysis, List.of(), conclusions, List.of(),
                List.of("saliency object extraction", "colour/texture/shape descriptors",
                        "single-linkage clustering"),
                List.of("image or video; a detector improves object quality but is not required"),
                List.of(ReIdResult.CAVEAT,
                        "Without a detector, objects are saliency blobs, so touching objects merge "
                                + "and fragmented objects split",
                        "Rotation, occlusion and strong illumination change lower the score; a low "
                                + "score does not prove different identity",
                        "Clustering is single-linkage: one loose pair can chain two groups"),
                opts, empty);
    }

    public SceneResult groupSimilarObjects(InputStream stream, String name,
                                           SceneOptions options) {
        Path temp = spool(stream, name);
        try {
            return groupSimilarObjects(temp, options);
        } finally {
            deleteQuietly(temp);
        }
    }

    /**
     * Compare two inputs: paired objects, objects only in A, only in B, and paired
     * objects whose position/size changed beyond thresholds. Video pairs also report
     * per-event-type deltas and changed regions.
     */
    public SceneResult compareInputs(Path first, Path second, SceneOptions options) {
        SceneOptions opts = options == null ? SceneOptions.defaults() : options;
        MediaType typeA = MediaInputs.detectType(first);
        MediaType typeB = MediaInputs.detectType(second);
        CompareResult comparison;
        if (typeA == MediaType.IMAGE && typeB == MediaType.IMAGE) {
            comparison = analyzer.compareImages(first, second, opts.analysis());
        } else if (typeA == MediaType.VIDEO && typeB == MediaType.VIDEO) {
            comparison = analyzer.compareVideos(first, second, opts.analysis());
        } else {
            return SceneResult.unsupported("inputComparison",
                    "unsupported pair " + typeA + "/" + typeB
                            + "; comparison needs image+image or video+video",
                    List.of("object extraction", "greedy appearance matching"),
                    List.of("two images or two videos of comparable viewpoint"));
        }
        Map<String, Object> conclusions = new LinkedHashMap<>();
        conclusions.put("mode", comparison.mode());
        conclusions.put("matched", comparison.matched().size());
        conclusions.put("movedOrDeformed", comparison.movedOrDeformed().size());
        conclusions.put("onlyA", comparison.onlyA().size());
        conclusions.put("onlyB", comparison.onlyB().size());
        conclusions.put("pairs", pairSummaries(comparison));
        conclusions.put("eventDelta", comparison.eventDelta());
        conclusions.put("changeRegionCount", comparison.changeRegions().size());
        conclusions.put("caveat", CompareResult.CAVEAT);

        AnalysisResult asAnalysis = new AnalysisResult(comparison.mode(), List.of(), List.of(),
                comparison.paramsUsed(), comparison.warnings(), comparison.diagnostics(), Map.of());
        boolean incomplete = comparison.matched().isEmpty() && comparison.movedOrDeformed().isEmpty();
        return finish("inputComparison", asAnalysis, List.of(), conclusions, List.of(),
                List.of("object extraction", "colour/texture/shape descriptors",
                        "greedy one-to-one matching", "event-count delta and change regions"),
                List.of("two images or two videos with comparable viewpoint and illumination",
                        "a detector improves object quality; without one, saliency blobs are used"),
                List.of(CompareResult.CAVEAT,
                        "Greedy matching is not optimal and can pair the wrong objects when scores "
                                + "are close",
                        "Video comparison has no temporal alignment: tracks are matched as whole "
                                + "tracks, not frame by frame",
                        "Illumination, scale and viewpoint differences shift similarity; a missing "
                                + "pair is not proof the object disappeared"),
                opts, incomplete);
    }

    public SceneResult compareInputs(InputStream first, String firstName,
                                     InputStream second, String secondName,
                                     SceneOptions options) {
        Path a = spool(first, firstName);
        Path b = null;
        try {
            b = spool(second, secondName);
            return compareInputs(a, b, options);
        } finally {
            deleteQuietly(a);
            deleteQuietly(b);
        }
    }

    // -------------------------------------------------------------- internals

    private SceneResult finish(String scene, AnalysisResult result, List<Event> events,
                               Map<String, Object> conclusions, List<AnalysisWarning> extra,
                               List<String> capabilities, List<String> upstream,
                               List<String> limitations, SceneOptions opts,
                               boolean missingOptionalInput) {
        List<String> allLimitations = new ArrayList<>(limitations);
        LinkedHashSet<String> dynamic = new LinkedHashSet<>();
        for (Event event : events) {
            dynamic.add(event.type().name() + ": " + event.type().unreliableWhen());
        }
        allLimitations.addAll(dynamic);
        SceneStatus status = status(result, extra, missingOptionalInput);
        return SceneResult.of(scene, status, result, events, conclusions, extra, capabilities,
                upstream, allLimitations);
    }

    private static SceneStatus status(AnalysisResult result, List<AnalysisWarning> extra,
                                      boolean missingOptionalInput) {
        if (result.diagnostics().framesProcessed() == 0
                && result.diagnostics().framesDecoded() == 0) {
            return SceneStatus.EMPTY;
        }
        if (missingOptionalInput || result.diagnostics().cancelled()
                || result.warnings().stream().anyMatch(w -> w.code().equals("FRAME_BUDGET"))
                || (extra != null && !extra.isEmpty())) {
            return SceneStatus.PARTIAL;
        }
        return SceneStatus.OK;
    }

    private static AnalysisOptions tunedOptions(SceneOptions scene) {
        AnalysisOptions analysis = scene.analysis();
        boolean hasGeometry = !scene.zones().isEmpty()
                || !scene.occupancyRegions().isEmpty() || !scene.lines().isEmpty();
        EventConfig config = hasGeometry
                ? mergeGeometry(analysis.eventConfig(), scene) : analysis.eventConfig();
        return AnalysisOptions.builder()
                .maxFrames(analysis.maxFrames())
                .sampleRate(analysis.sampleRate())
                .pdfDpi(analysis.pdfDpi())
                .computeFlow(analysis.computeFlow())
                .cancellationToken(analysis.cancellationToken())
                .overrides(analysis.overrides())
                .eventConfig(config)
                .maxEvidence(analysis.maxEvidence())
                .textParagraphs(analysis.textMaxParagraphChars(), analysis.textMinParagraphChars())
                .collectAppearance(analysis.collectAppearance())
                .build();
    }

    private static EventConfig mergeGeometry(EventConfig base, SceneOptions scene) {
        EventConfig.Builder builder = EventConfig.builder()
                .zones(scene.zones().isEmpty() ? base.zones() : scene.zones())
                .occupancyRegions(scene.occupancyRegions().isEmpty()
                        ? base.occupancyRegions() : scene.occupancyRegions())
                .lines(scene.lines().isEmpty() ? base.lines() : scene.lines())
                .dwell(base.dwellFrames(), base.dwellRadius())
                .crowd(base.crowdMinCount(), base.crowdFrames(), base.crowdRegion())
                .direction(base.allowedDirectionDegrees(), base.wrongWayAngleDegrees(),
                        base.minDirectionSpeed(), base.directionWindow())
                .directionChange(base.directionChangeDegrees(), base.directionChangeFrames())
                .running(base.runningSpeed(), base.runningFrames(), base.stopSpeed(),
                        base.priorRunningSpeed(), base.stopFrames())
                .fall(base.fallAspectRatio(), base.uprightAspectRatio(), base.fallFrames())
                .objects(base.minObjectArea(), base.staticMovementPx(), base.abandonedFrames(),
                        base.removalFrames(), base.ownerDistance())
                .occupancy(base.occupiedCoverage(), base.vacantCoverage(), base.occupancyFrames())
                .trackLifecycle(base.trackInterruptedFrames())
                .occlusion(base.occlusionIoU())
                .camera(base.cameraShiftPx(), base.cameraShakeAngleVariance(),
                        base.obscuredCoverage(), base.cameraFrames(), base.sceneChangeDelta())
                .noDetection(base.noDetectionFrames(), base.noDetectionCoverage())
                .speedAnomaly(base.speedZScore(), base.speedHistory())
                .following(base.followDistance(), base.followCosine(), base.followFrames())
                .defect(base.defectScoreThreshold())
                .merging(base.mergeGapFrames(), base.duplicateCooldownFrames());
        if (!base.disabledRules().isEmpty()) {
            builder.disableRules(base.disabledRules().toArray(String[]::new));
        }
        return builder.build();
    }

    private static Map<String, Integer> counts(List<Event> events) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (EventType type : EventType.values()) {
            int count = countType(events, type);
            if (count > 0) {
                counts.put(type.name(), count);
            }
        }
        return counts;
    }

    private static int countType(List<Event> events, EventType type) {
        int count = 0;
        for (Event event : events) {
            if (event.type() == type) {
                count++;
            }
        }
        return count;
    }

    private static List<Event> filter(List<Event> events, Set<EventType> types) {
        List<Event> selected = new ArrayList<>();
        for (Event event : events) {
            if (types.contains(event.type())) {
                selected.add(event);
            }
        }
        return selected;
    }

    private static List<Map<String, Object>> summaries(List<Event> events, int limit) {
        List<Map<String, Object>> summaries = new ArrayList<>();
        for (Event event : events) {
            if (summaries.size() >= limit) {
                break;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("type", event.type().name());
            item.put("startFrame", event.startFrame());
            item.put("endFrame", event.endFrame());
            item.put("trackIds", event.trackIds());
            item.put("severity", event.severity().name());
            item.put("confidence", event.confidence());
            item.put("rules", event.ruleIds());
            item.put("notes", event.notes());
            summaries.add(item);
        }
        return summaries;
    }

    private static List<String> zoneIds(List<Zone> zones) {
        List<String> ids = new ArrayList<>();
        for (Zone zone : zones) {
            ids.add(zone.id());
        }
        return ids;
    }

    private static List<String> lineIds(List<CrossLine> lines) {
        List<String> ids = new ArrayList<>();
        for (CrossLine line : lines) {
            ids.add(line.id());
        }
        return ids;
    }

    private static Map<String, Object> lineCounts(List<Event> events) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (Event event : events) {
            if (event.type() != EventType.PEAK_COUNT) {
                continue;
            }
            String crossings = event.notes().get("crossings");
            if (crossings == null || crossings.isBlank()) {
                continue;
            }
            for (String part : crossings.split(";")) {
                int colon = part.indexOf(':');
                if (colon <= 0) {
                    continue;
                }
                String id = part.substring(0, colon);
                Map<String, Integer> values = new LinkedHashMap<>();
                for (String pair : part.substring(colon + 1).split(",")) {
                    int eq = pair.indexOf('=');
                    if (eq <= 0) {
                        continue;
                    }
                    try {
                        values.put(pair.substring(0, eq).trim(),
                                Integer.parseInt(pair.substring(eq + 1).trim()));
                    } catch (NumberFormatException ignored) {
                        // Ignore malformed counters instead of failing the scene.
                    }
                }
                result.put(id, values);
            }
        }
        return result;
    }

    private static Integer peakCount(List<Event> events) {
        for (Event event : events) {
            if (event.type() != EventType.PEAK_COUNT) {
                continue;
            }
            String value = event.notes().get("peakCount");
            if (value != null) {
                try {
                    return Integer.valueOf(value);
                } catch (NumberFormatException ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    private static Map<String, Object> occupancy(List<Event> events) {
        Map<String, Object> regions = new LinkedHashMap<>();
        for (Event event : events) {
            if (event.type() != EventType.REGION_OCCUPIED
                    && event.type() != EventType.REGION_VACANT) {
                continue;
            }
            String zone = event.notes().get("zone");
            if (zone == null) {
                continue;
            }
            @SuppressWarnings("unchecked")
            Map<String, Integer> values = (Map<String, Integer>) regions.computeIfAbsent(
                    zone, ignored -> new LinkedHashMap<String, Integer>());
            values.merge(event.type() == EventType.REGION_OCCUPIED ? "occupied" : "vacant", 1,
                    Integer::sum);
        }
        return regions;
    }

    private static int regionCount(LayoutResult layout) {
        int count = 0;
        for (PageLayout page : layout.pages()) {
            count += page.regions().size();
        }
        return count;
    }

    private static int tableCount(LayoutResult layout) {
        int count = 0;
        for (PageLayout page : layout.pages()) {
            count += page.tables().size();
        }
        return count;
    }

    private static Map<String, Integer> regionTypes(LayoutResult layout) {
        Map<String, Integer> types = new LinkedHashMap<>();
        if (layout == null) {
            return types;
        }
        for (PageLayout page : layout.pages()) {
            for (Region region : page.regions()) {
                types.merge(region.type().name(), 1, Integer::sum);
            }
        }
        return types;
    }

    private static List<List<Integer>> readingOrder(LayoutResult layout) {
        List<List<Integer>> order = new ArrayList<>();
        if (layout == null) {
            return order;
        }
        for (PageLayout page : layout.pages()) {
            order.add(page.readingOrder());
        }
        return order;
    }

    private static List<Map<String, Object>> pairSummaries(CompareResult result) {
        List<Map<String, Object>> pairs = new ArrayList<>();
        addPairs(pairs, result.matched(), "matched");
        addPairs(pairs, result.movedOrDeformed(), "movedOrDeformed");
        return pairs;
    }

    private static void addPairs(List<Map<String, Object>> target, List<CompareResult.Pair> pairs,
                                 String state) {
        for (CompareResult.Pair pair : pairs) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("state", state);
            item.put("idA", pair.idA());
            item.put("idB", pair.idB());
            item.put("similarity", pair.similarity());
            item.put("colorSimilarity", pair.colorSimilarity());
            item.put("textureSimilarity", pair.textureSimilarity());
            item.put("shapeSimilarity", pair.shapeSimilarity());
            item.put("centerShiftPx", pair.centerShiftPx());
            item.put("areaChangeRatio", pair.areaChangeRatio());
            target.add(item);
        }
    }

    private static Path spool(InputStream stream, String name) {
        if (stream == null) {
            throw new InvalidInputException("stream is null");
        }
        try {
            Path temp = Files.createTempFile("visionkit-scene-", ".bin");
            Files.copy(stream, temp, StandardCopyOption.REPLACE_EXISTING);
            return temp;
        } catch (IOException e) {
            throw new VisionException(ErrorCode.INVALID_INPUT,
                    "cannot buffer scene input: " + e.getMessage(),
                    Map.of("name", name == null ? "stream" : name), false, e);
        }
    }

    private static void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // Best effort: a leftover temp file does not affect the result.
        }
    }
}
