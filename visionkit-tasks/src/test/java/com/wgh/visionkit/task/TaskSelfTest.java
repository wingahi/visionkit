package com.wgh.visionkit.task;

import com.wgh.visionkit.api.FrameMeta;
import com.wgh.visionkit.api.FrameSequence;
import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.PixelFormat;
import com.wgh.visionkit.api.Point2D;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.events.CrossLine;
import com.wgh.visionkit.events.EventConfig;
import com.wgh.visionkit.events.EventType;
import com.wgh.visionkit.events.Zone;
import com.wgh.visionkit.layout.LayoutResult;
import com.wgh.visionkit.layout.RegionType;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.jcodec.api.awt.AWTSequenceEncoder;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Plain-JDK self checks for {@code visionkit-tasks} with real files:
 * H.264 MP4, PNG and PDF, plus cancellation.
 */
public final class TaskSelfTest {
    private static int checks;

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("visionkit-task-test");
        try {
            Path video = video(dir);
            Path image = image(dir);
            Path pdf = pdf(dir);
            text(dir);
            AnalysisOptions options = AnalysisOptions.builder()
                    .maxFrames(24)
                    .eventConfig(EventConfig.builder()
                            .zones(List.of(new Zone("gate", new Rect(80, 0, 160, 120))))
                            .lines(List.of(new CrossLine("door", new Point2D(0, 100),
                                    new Point2D(160, 100), true)))
                            .running(5, 3, 0.5, 4, 2)
                            .merging(2, 0)
                            .build())
                    .build();
            videoAnalysis(video, options);
            imageAnalysis(image);
            pdfAnalysis(pdf);
            reidImage(image);
            compareImage(dir);
            reidAndCompareVideo(video, options);
            cancellation(options);
            System.out.println("ALL TASK SELF-CHECKS PASSED (" + checks + " assertions)");
        } finally {
            deleteTree(dir);
        }
    }

    private static void videoAnalysis(Path video, AnalysisOptions options) {
        long time = System.nanoTime();
        AnalysisResult result = new VisionAnalyzer().analyzeVideo(video, options);
        long millis = (System.nanoTime() - time) / 1_000_000L;
        check(result.kind().equals("video"), "video kind");
        check(result.diagnostics().framesProcessed() >= 20,
                "processed frames " + result.diagnostics().framesProcessed());
        check(result.diagnostics().framesDecoded() >= result.diagnostics().framesProcessed(),
                "decoded >= processed");
        check(result.paramsUsed().containsKey("tileSize"), "paramsUsed has tileSize");
        check(result.paramsUsed().containsKey("varThreshold"), "paramsUsed has varThreshold");
        check(result.paramsUsed().containsKey("maxAge"), "paramsUsed has maxAge");
        check(result.paramsUsed().containsKey("noiseSigma"), "paramsUsed has noiseSigma");
        check(!result.events().isEmpty(), "video produced events");
        check(result.events().stream().anyMatch(e -> e.type() == EventType.PEAK_COUNT),
                "peak count summary event");
        check(result.artifacts().containsKey("changePoints"), "change points artifact");
        check(result.diagnostics().elapsedMillis() >= 0, "elapsed recorded");
        System.out.printf("video: %d frames, %d events, %d ms, heapDelta=%d KB%n",
                result.diagnostics().framesProcessed(), result.events().size(), millis,
                result.diagnostics().peakHeapDeltaBytes() / 1024);
    }

    private static void imageAnalysis(Path image) {
        AnalysisResult result = new VisionAnalyzer().analyzeImage(image,
                AnalysisOptions.defaults());
        check(result.kind().equals("image"), "image kind");
        check(result.artifacts().containsKey("segmentation"), "segmentation artifact");
        check(result.artifacts().containsKey("rpca"), "rpca artifact");
        check(!result.evidence().isEmpty(), "image evidence");
        check(result.paramsUsed().containsKey("rpcaThreshold"), "rpca threshold derived");
        check(result.diagnostics().framesProcessed() == 1, "one image frame");
        System.out.printf("image: %d evidence, %d ms%n", result.evidence().size(),
                result.diagnostics().elapsedMillis());
    }

    private static void pdfAnalysis(Path pdf) {
        AnalysisResult viaImage = new VisionAnalyzer().analyzeImage(pdf,
                AnalysisOptions.defaults());
        check(viaImage.kind().equals("pdf"), "pdf image kind");
        LayoutResult layout = viaImage.artifact("layout", LayoutResult.class);
        check(layout != null && !layout.pages().isEmpty(), "pdf layout pages");
        check(viaImage.paramsUsed().containsKey("pages"), "pdf pages param");
        check(viaImage.evidence().stream().anyMatch(e -> e.kind().equals("layout-region")),
                "pdf layout evidence");

        AnalysisResult viaText = new VisionAnalyzer().analyzeText(pdf,
                AnalysisOptions.defaults());
        check(viaText.kind().equals("pdf-text"), "pdf text kind");
        LayoutResult textLayout = viaText.artifact("layout", LayoutResult.class);
        check(textLayout != null && !textLayout.pages().isEmpty(), "pdf text layout");
        boolean title = textLayout.pages().stream().flatMap(p -> p.regions().stream())
                .anyMatch(r -> r.type() == RegionType.TITLE);
        check(title, "font-size distribution marks a title region");
        check((Double) viaText.paramsUsed().get("titleFontScale") > 1.3,
                "title scale derived from font sizes");
        System.out.println("pdf: layout regions=" + textLayout.pages().get(0).regions().size()
                + ", titleScale=" + viaText.paramsUsed().get("titleFontScale"));
    }

    private static void text(Path dir) throws Exception {
        StringBuilder longParagraph = new StringBuilder();
        for (int i = 0; i < 60; i++) {
            longParagraph.append("This is a long sentence about the foreground module. ");
        }
        String text = "VisionKit Report\n\n" + longParagraph + "\n\nSecond paragraph with fewer words.";
        Path file = dir.resolve("notes.txt");
        Files.writeString(file, text);
        AnalysisResult result = new VisionAnalyzer().analyzeText(file,
                AnalysisOptions.defaults());
        check(result.kind().equals("text"), "text kind");
        @SuppressWarnings("unchecked")
        List<String> paragraphs = (List<String>) result.artifacts().get("textParagraphs");
        check(paragraphs != null && paragraphs.size() >= 3,
                "paragraph split count " + (paragraphs == null ? 0 : paragraphs.size()));
        check(paragraphs.stream().allMatch(p -> p.length() <= 800 + 200),
                "paragraphs respect max chars (sentence-aware)");
        check(result.warnings().stream().anyMatch(w -> w.code().equals("TEXT_FONT_SIZE_UNKNOWN")),
                "plain text warns about unknown font size");
        check(result.artifacts().containsKey("layout"), "text layout artifact");
        System.out.println("text: paragraphs=" + paragraphs.size() + ", pages="
                + result.paramsUsed().get("pages"));
    }

    private static void reidImage(Path image) {
        ReIdResult result = new VisionAnalyzer().reidentifyImage(image,
                AnalysisOptions.defaults());
        check(result.kind().equals("image-reid"), "image reid kind");
        check(!result.objects().isEmpty(), "image reid objects");
        check(!result.groups().isEmpty(), "image reid groups");
        check(result.groups().stream().anyMatch(g -> g.objectIds().size() >= 2),
                "same-colour blobs grouped");
        check(result.paramsUsed().containsKey("clusterThreshold"), "cluster threshold reported");
        System.out.println("image-reid: objects=" + result.objects().size() + ", groups="
                + result.groups().size());
    }

    private static void compareImage(Path dir) throws Exception {
        Path a = dir.resolve("a.png");
        Path b = dir.resolve("b.png");
        writeObjects(a, 20, 100, null);
        writeObjects(b, 30, 100, new Rect(60, 80, 80, 100));
        CompareResult result = new VisionAnalyzer().compareImages(a, b,
                AnalysisOptions.defaults());
        check(result.mode().equals("image-image"), "image compare mode");
        check(!result.matched().isEmpty(), "image compare matched");
        check(!result.movedOrDeformed().isEmpty(), "shifted red object reported as moved");
        check(!result.onlyB().isEmpty(), "new green object is onlyB");
        check(result.paramsUsed().containsKey("matchThreshold"), "match threshold reported");
        System.out.println("image-compare: matched=" + result.matched().size()
                + ", moved=" + result.movedOrDeformed().size() + ", onlyB="
                + result.onlyB().size());
    }

    private static void reidAndCompareVideo(Path video, AnalysisOptions options) {
        ReIdResult reid = new VisionAnalyzer().reidentifyVideo(video, options);
        check(reid.kind().equals("video-reid"), "video reid kind");
        check(!reid.objects().isEmpty(), "video reid tracks");
        check(!reid.groups().isEmpty(), "video reid groups");
        CompareResult compare = new VisionAnalyzer().compareVideos(video, video, options);
        check(compare.mode().equals("video-video"), "video compare mode");
        int pairs = compare.matched().size() + compare.movedOrDeformed().size();
        check(pairs > 0, "same video yields matched tracks");
        check(compare.paramsUsed().containsKey("trackMatched"), "track delta reported");
        check(compare.eventDelta() != null, "event delta reported");
        System.out.println("video-reid: objects=" + reid.objects().size() + ", groups="
                + reid.groups().size() + "; video-compare: pairs=" + pairs
                + ", eventDelta=" + compare.eventDelta());
    }

    private static void cancellation(AnalysisOptions base) {
        CancellationToken token = new CancellationToken();
        AnalysisOptions options = AnalysisOptions.builder().maxFrames(100)
                .cancellationToken(token).build();
        FrameSequence frames = new FrameSequence() {
            private int index = -1;
            private ImageFrame current;

            @Override
            public boolean next() {
                index++;
                if (index >= 20) {
                    return false;
                }
                if (index == 5) {
                    token.cancel();
                }
                current = grayFrame(index);
                return true;
            }

            @Override
            public ImageFrame current() {
                return current;
            }

            @Override
            public FrameMeta meta() {
                return new FrameMeta(10.0, 20, 100_000_000L);
            }

            @Override
            public void close() {
            }
        };
        AnalysisResult result = new VisionAnalyzer().analyzeFrames(frames, options);
        check(result.diagnostics().cancelled(), "cancellation recorded");
        check(result.diagnostics().framesProcessed() <= 6,
                "stopped near the cancellation point: " + result.diagnostics().framesProcessed());
        check(result.warnings().stream().anyMatch(w -> w.code().equals("CANCELLED")),
                "cancellation warning");
        System.out.println("cancellation: frames=" + result.diagnostics().framesProcessed());
    }

    // ----------------------------------------------------------------- fixtures

    private static Path video(Path dir) throws Exception {
        File file = dir.resolve("scene.mp4").toFile();
        AWTSequenceEncoder encoder = AWTSequenceEncoder.createSequenceEncoder(file, 10);
        for (int i = 0; i < 24; i++) {
            BufferedImage image = new BufferedImage(160, 120, BufferedImage.TYPE_3BYTE_BGR);
            Graphics2D g = image.createGraphics();
            g.setColor(new Color(245, 245, 245));
            g.fillRect(0, 0, 160, 120);
            g.setColor(new Color(210, 30, 30));
            int x = 10 + i * 5;
            int y = 40 + i * 2;
            g.fillRect(x, y, 24, 30);
            g.setColor(new Color(30, 60, 210));
            g.fillRect(120, 20, 20, 20);
            g.dispose();
            encoder.encodeImage(image);
        }
        encoder.finish();
        return file.toPath();
    }

    private static Path image(Path dir) throws Exception {
        Path file = dir.resolve("objects.png");
        BufferedImage image = new BufferedImage(160, 120, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(new Color(250, 250, 250));
        g.fillRect(0, 0, 160, 120);
        g.setColor(new Color(210, 30, 30));
        g.fillRect(20, 20, 20, 20);
        g.setColor(new Color(210, 30, 30));
        g.fillRect(100, 20, 20, 20);
        g.setColor(new Color(30, 60, 210));
        g.fillRect(60, 80, 20, 20);
        g.setColor(new Color(20, 20, 20));
        g.setStroke(new BasicStroke(2f));
        g.drawLine(10, 108, 150, 108);
        g.dispose();
        ImageIO.write(image, "png", file.toFile());
        return file;
    }

    private static void writeObjects(Path file, int redX, int blueX, Rect green) throws Exception {
        BufferedImage image = new BufferedImage(160, 120, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(new Color(250, 250, 250));
        g.fillRect(0, 0, 160, 120);
        g.setColor(new Color(210, 30, 30));
        g.fillRect(redX, 20, 20, 20);
        g.setColor(new Color(30, 60, 210));
        g.fillRect(blueX, 20, 20, 20);
        if (green != null) {
            g.setColor(new Color(30, 170, 60));
            g.fillRect(Math.round(green.x1()), Math.round(green.y1()),
                    Math.round(green.width()), Math.round(green.height()));
        }
        g.dispose();
        ImageIO.write(image, "png", file.toFile());
    }

    private static Path pdf(Path dir) throws Exception {
        Path file = dir.resolve("report.pdf");
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                line(content, "VisionKit Report", 72, 760, 26,
                        Standard14Fonts.FontName.HELVETICA_BOLD);
                line(content, "This paragraph describes the layout module.", 72, 700, 11,
                        Standard14Fonts.FontName.HELVETICA);
                line(content, "It contains two body lines.", 72, 684, 11,
                        Standard14Fonts.FontName.HELVETICA);
                line(content, "Footer", 72, 80, 9,
                        Standard14Fonts.FontName.HELVETICA);
            }
            document.save(file.toFile());
        }
        return file;
    }

    private static void line(PDPageContentStream content, String text, float x, float y,
                             float size, Standard14Fonts.FontName font) throws Exception {
        content.beginText();
        content.setFont(new PDType1Font(font), size);
        content.newLineAtOffset(x, y);
        content.showText(text);
        content.endText();
    }

    private static ImageFrame grayFrame(int index) {
        int width = 160;
        int height = 120;
        byte[] data = new byte[width * height];
        java.util.Arrays.fill(data, (byte) 240);
        int x = 10 + index * 5;
        for (int y = 40; y < 70; y++) {
            for (int px = x; px < Math.min(width, x + 24); px++) {
                data[y * width + px] = (byte) 40;
            }
        }
        return ImageFrame.wrap(width, height, width, PixelFormat.GRAY8,
                ByteBuffer.wrap(data), index, index * 100_000_000L);
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void deleteTree(Path dir) {
        try (var stream = Files.walk(dir)) {
            stream.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (Exception ignored) {
                    // Best effort.
                }
            });
        } catch (Exception ignored) {
            // Best effort.
        }
    }
}
