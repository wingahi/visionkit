package com.wgh.visionkit.task;

import com.wgh.visionkit.api.BackendInfo;
import com.wgh.visionkit.api.PageSize;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.layout.LayoutAnalyzer;
import com.wgh.visionkit.layout.LayoutConfig;
import com.wgh.visionkit.layout.LayoutInput;
import com.wgh.visionkit.layout.LayoutResult;
import com.wgh.visionkit.layout.PageLayout;
import com.wgh.visionkit.layout.Region;
import com.wgh.visionkit.layout.TextBlock;
import com.wgh.visionkit.media.MediaInputs;
import com.wgh.visionkit.media.MediaType;
import com.wgh.visionkit.media.PdfDocumentSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Text/document pipeline: paragraph splitting and layout structuring. */
final class TextPipeline {
    private static final float PAGE_WIDTH = 794f;
    private static final float PAGE_HEIGHT = 1123f;
    private static final float MARGIN = 64f;
    private static final float LINE_HEIGHT = 18f;
    private static final float BODY_FONT = 12f;
    private static final int CHARS_PER_LINE = 86;
    private static final Pattern BLANK_LINE = Pattern.compile("\\n\\s*\\n+");
    private static final Pattern SENTENCE = Pattern.compile("(?<=[。！？!?.;；])");

    private TextPipeline() {
    }

    static AnalysisResult analyzeText(String text, AnalysisOptions options, long startNanos,
                                      long heapBefore) {
        List<AnalysisWarning> warnings = new ArrayList<>();
        if (text == null || text.isBlank()) {
            warnings.add(AnalysisWarning.of("EMPTY_TEXT", "input text is empty"));
            return emptyResult(options, warnings, startNanos, heapBefore, "text");
        }
        List<String> paragraphs = splitParagraphs(text, options.textMaxParagraphChars(),
                options.textMinParagraphChars());
        List<LayoutInput> inputs = new ArrayList<>();
        List<TextBlock> allBlocks = new ArrayList<>();
        List<PageLayout> pages = new ArrayList<>();
        float y = MARGIN;
        List<TextBlock> current = new ArrayList<>();
        for (int i = 0; i < paragraphs.size(); i++) {
            String paragraph = paragraphs.get(i);
            int lines = Math.max(1, (int) Math.ceil(paragraph.length() / (double) CHARS_PER_LINE));
            int maxLine = Math.min(CHARS_PER_LINE, Math.max(1, paragraph.length()));
            float height = lines * LINE_HEIGHT;
            if (y + height > PAGE_HEIGHT - MARGIN && !current.isEmpty()) {
                inputs.add(new LayoutInput(new PageSize(Math.round(PAGE_WIDTH),
                        Math.round(PAGE_HEIGHT)), current, List.of(), List.of()));
                current = new ArrayList<>();
                y = MARGIN;
            }
            Rect bbox = new Rect(MARGIN, y, MARGIN + Math.min(PAGE_WIDTH - 2 * MARGIN,
                    maxLine * 7.2f), y + height);
            TextBlock block = new TextBlock(paragraph, bbox, BODY_FONT, 0.5f);
            current.add(block);
            allBlocks.add(block);
            y += height + 8f;
        }
        if (!current.isEmpty()) {
            inputs.add(new LayoutInput(new PageSize(Math.round(PAGE_WIDTH), Math.round(PAGE_HEIGHT)),
                    current, List.of(), List.of()));
        }
        // Plain text has no real font sizes; the synthetic 12pt blocks must not be
        // mistaken for measured sizes, otherwise the "unknown font size" warning is lost.
        ParamDeriver.Params params = ParamDeriver.deriveTextLayout(Math.round(PAGE_WIDTH),
                Math.round(PAGE_HEIGHT), List.of(), options.overrides(), warnings);
        LayoutResult layout = layoutPages(inputs, params.layout, params.titleFontScale);
        pages.addAll(layout.pages());

        List<TaskEvidence> evidence = new ArrayList<>();
        for (PageLayout page : layout.pages()) {
            for (Region region : page.regions()) {
                if (evidence.size() >= options.maxEvidence()) {
                    break;
                }
                evidence.add(new TaskEvidence(page.pageNo(), 0L, "layout-region",
                        region.bbox(), null, Map.of("page", page.pageNo(),
                                "type", region.type().name(),
                                "confidence", region.confidence())));
            }
        }
        if (paragraphs.size() > 500) {
            warnings.add(AnalysisWarning.of("MANY_PARAGRAPHS",
                    paragraphs.size() + " paragraphs; layout analysis may be slow"));
        }
        Map<String, Object> paramsUsed = params.asMap();
        paramsUsed.put("capability", "analyzeText");
        paramsUsed.put("paragraphs", paragraphs.size());
        paramsUsed.put("pages", layout.pages().size());
        paramsUsed.put("chars", text.length());
        Map<String, Object> artifacts = new LinkedHashMap<>();
        artifacts.put("textParagraphs", paragraphs);
        artifacts.put("textBlocks", allBlocks);
        artifacts.put("layout", layout);
        long elapsed = (System.nanoTime() - startNanos) / 1_000_000L;
        return new AnalysisResult("text", List.of(), evidence, paramsUsed, warnings,
                new AnalysisDiagnostics(1, 1, elapsed,
                        Math.max(0, usedHeap() - heapBefore), BackendInfo.pureJava().name(),
                        false, Map.of("paragraphs", paragraphs.size(),
                        "pages", layout.pages().size())), artifacts);
    }

    static AnalysisResult analyzeFile(Path file, AnalysisOptions options, long startNanos,
                                      long heapBefore) {
        MediaType type = MediaInputs.detectType(file);
        if (type == MediaType.PDF) {
            return analyzePdfText(file, options, startNanos, heapBefore);
        }
        String text;
        try {
            text = Files.readString(file, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new com.wgh.visionkit.api.VisionException(
                    com.wgh.visionkit.api.ErrorCode.INVALID_INPUT,
                    "cannot read text file: " + e.getMessage(),
                    Map.of("file", file.toString()), false, e);
        }
        return analyzeText(text, options, startNanos, heapBefore);
    }

    private static AnalysisResult analyzePdfText(Path file, AnalysisOptions options,
                                                 long startNanos, long heapBefore) {
        List<AnalysisWarning> warnings = new ArrayList<>();
        List<LayoutInput> inputs = new ArrayList<>();
        List<TextBlock> allBlocks = new ArrayList<>();
        try (PdfDocumentSource pdf = MediaInputs.openPdf(file)) {
            int pageCount = Math.min(pdf.pageCount(), options.maxFrames());
            for (int page = 0; page < pageCount; page++) {
                LayoutInput input = pdf.layoutInput(page);
                inputs.add(input);
                allBlocks.addAll(input.textBlocks());
            }
            if (pdf.pageCount() > pageCount) {
                warnings.add(AnalysisWarning.of("PAGE_BUDGET",
                        "only " + pageCount + " of " + pdf.pageCount()
                                + " pages were analysed (maxFrames)"));
            }
        }
        if (allBlocks.isEmpty()) {
            warnings.add(AnalysisWarning.of("NO_TEXT_LAYER",
                    "PDF has no extractable text layer"));
        }
        ParamDeriver.Params params = ParamDeriver.deriveTextLayout(
                inputs.isEmpty() ? Math.round(PAGE_WIDTH) : inputs.get(0).pageSize().width(),
                inputs.isEmpty() ? Math.round(PAGE_HEIGHT) : inputs.get(0).pageSize().height(),
                allBlocks, options.overrides(), warnings);
        LayoutResult layout = layoutPages(inputs, params.layout, params.titleFontScale);
        List<TaskEvidence> evidence = new ArrayList<>();
        for (PageLayout page : layout.pages()) {
            for (Region region : page.regions()) {
                if (evidence.size() >= options.maxEvidence()) {
                    break;
                }
                evidence.add(new TaskEvidence(page.pageNo(), 0L, "layout-region",
                        region.bbox(), null, Map.of("page", page.pageNo(),
                                "type", region.type().name(),
                                "confidence", region.confidence())));
            }
        }
        Map<String, Object> paramsUsed = params.asMap();
        paramsUsed.put("capability", "analyzeText");
        paramsUsed.put("pages", layout.pages().size());
        paramsUsed.put("blocks", allBlocks.size());
        Map<String, Object> artifacts = new LinkedHashMap<>();
        artifacts.put("layout", layout);
        artifacts.put("textBlocks", allBlocks);
        long elapsed = (System.nanoTime() - startNanos) / 1_000_000L;
        return new AnalysisResult("pdf-text", List.of(), evidence, paramsUsed, warnings,
                new AnalysisDiagnostics(1, 1, elapsed,
                        Math.max(0, usedHeap() - heapBefore), BackendInfo.pureJava().name(),
                        false, Map.of("pages", layout.pages().size(),
                        "blocks", allBlocks.size())), artifacts);
    }

    private static LayoutResult layoutPages(List<LayoutInput> inputs, LayoutConfig config,
                                            double titleScale) {
        LayoutAnalyzer analyzer = new LayoutAnalyzer();
        List<PageLayout> pages = new ArrayList<>();
        List<com.wgh.visionkit.api.LayoutWarning> warnings = new ArrayList<>();
        for (int i = 0; i < inputs.size(); i++) {
            LayoutResult result = analyzer.analyze(inputs.get(i), config);
            LayoutResult reclassified = ImagePipeline.reclassify(result,
                    inputs.get(i).textBlocks(), titleScale);
            for (PageLayout page : reclassified.pages()) {
                pages.add(new PageLayout(i, page.regions(), page.readingOrder(), page.tables()));
            }
            warnings.addAll(reclassified.warnings());
        }
        return new LayoutResult(pages, warnings);
    }

    /** Splits on blank lines, then on sentence boundaries when a paragraph is too long. */
    static List<String> splitParagraphs(String text, int maxChars, int minChars) {
        String normalised = text.replace("\r\n", "\n").replace('\r', '\n').trim();
        List<String> paragraphs = new ArrayList<>();
        for (String block : BLANK_LINE.split(normalised)) {
            String trimmed = block.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (trimmed.length() <= maxChars) {
                paragraphs.add(trimmed);
                continue;
            }
            StringBuilder current = new StringBuilder();
            for (String sentence : SENTENCE.split(trimmed)) {
                if (sentence.isEmpty()) {
                    continue;
                }
                if (current.length() + sentence.length() > maxChars && current.length() > 0) {
                    paragraphs.add(current.toString().trim());
                    current.setLength(0);
                }
                if (sentence.length() > maxChars) {
                    for (int start = 0; start < sentence.length(); start += maxChars) {
                        int end = Math.min(sentence.length(), start + maxChars);
                        paragraphs.add(sentence.substring(start, end).trim());
                    }
                } else {
                    current.append(sentence);
                }
            }
            if (current.length() > 0) {
                paragraphs.add(current.toString().trim());
            }
        }
        List<String> merged = new ArrayList<>();
        for (String paragraph : paragraphs) {
            if (!merged.isEmpty() && paragraph.length() < minChars
                    && merged.get(merged.size() - 1).length() + paragraph.length() <= maxChars) {
                int last = merged.size() - 1;
                merged.set(last, merged.get(last) + " " + paragraph);
            } else {
                merged.add(paragraph);
            }
        }
        return merged;
    }

    private static AnalysisResult emptyResult(AnalysisOptions options,
                                              List<AnalysisWarning> warnings, long startNanos,
                                              long heapBefore, String kind) {
        long elapsed = (System.nanoTime() - startNanos) / 1_000_000L;
        return new AnalysisResult(kind, List.of(), List.of(), Map.of("capability", "analyzeText"),
                warnings, new AnalysisDiagnostics(0, 0, elapsed,
                Math.max(0, usedHeap() - heapBefore), BackendInfo.pureJava().name(), false,
                Map.of()), Map.of());
    }

    private static long usedHeap() {
        Runtime runtime = Runtime.getRuntime();
        return runtime.totalMemory() - runtime.freeMemory();
    }
}
