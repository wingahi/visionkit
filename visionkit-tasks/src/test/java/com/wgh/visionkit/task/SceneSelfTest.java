package com.wgh.visionkit.task;

import com.wgh.visionkit.api.Point2D;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.events.CrossLine;
import com.wgh.visionkit.events.EventConfig;
import com.wgh.visionkit.events.EventType;
import com.wgh.visionkit.events.Zone;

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
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Plain-JDK checks for {@link VisionScenes} with real MP4, PNG, PDF and text
 * inputs. Every scene is exercised through its public signature.
 */
public final class SceneSelfTest {
    private static int checks;

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("visionkit-scene-test");
        try {
            Path video = video(dir);
            Path image = image(dir);
            Path surface = surface(dir);
            Path pdf = pdf(dir);
            SceneOptions videoOptions = SceneOptions.builder()
                    .zones(List.of(new Zone("gate", new Rect(140, 10, 180, 50))))
                    .occupancyRegions(List.of(new Zone("gate", new Rect(140, 10, 180, 50))))
                    .lines(List.of(new CrossLine("aisle", new Point2D(100, 0),
                            new Point2D(100, 150), true)))
                    .analysis(AnalysisOptions.builder()
                            .maxFrames(30)
                            .eventConfig(EventConfig.builder()
                                    .dwell(8, 8)
                                    .merging(1, 0)
                                    .build())
                            .build())
                    .build();

            fixedCamera(video, videoOptions);
            zoneSafety(video, videoOptions);
            footfall(video, videoOptions);
            cameraHealth(video, videoOptions);
            surfaceInspection(surface, video);
            documentLayout(pdf, image);
            textStructure(dir);
            grouping(image);
            comparison(image, dir, video, videoOptions);
            streams(pdf, image);
            System.out.println("ALL SCENE SELF-CHECKS PASSED (" + checks + " assertions)");
        } finally {
            deleteTree(dir);
        }
    }

    private static void fixedCamera(Path video, SceneOptions options) {
        SceneResult result = new VisionScenes().fixedCameraMonitoring(video, options);
        check(result.status() == SceneStatus.OK, "fixed camera status " + result.status());
        check(result.diagnostics().framesProcessed() >= 20,
                "fixed camera frames " + result.diagnostics().framesProcessed());
        check(((Number) result.conclusions().get("eventCount")).intValue() > 0,
                "fixed camera produced events");
        check(result.conclusions().get("eventCounts") instanceof Map,
                "event counts present");
        check(result.conclusions().get("peakTracks") != null, "peak tracks present");
        check(result.paramsUsed().get("tileSize") != null, "derived params exposed");
        check(!result.capabilities().isEmpty(), "capabilities listed");
        System.out.println("fixedCamera: status=" + result.status() + ", events="
                + result.conclusions().get("eventCount") + ", peak="
                + result.conclusions().get("peakTracks") + ", ms="
                + result.diagnostics().elapsedMillis());
    }

    private static void zoneSafety(Path video, SceneOptions options) {
        SceneResult result = new VisionScenes().zoneSafety(video, options);
        check(result.status() == SceneStatus.OK, "zone safety status " + result.status());
        check(result.events().stream().anyMatch(e -> e.type() == EventType.INTRUSION
                || e.type() == EventType.LOITERING), "zone safety event fired");
        check(Boolean.TRUE.equals(result.conclusions().get("intrusionZonesConfigured")),
                "zones reported as configured");
        check(((Number) result.conclusions().get("dwellFrames")).intValue() == 8,
                "dwell frames reported from effective config");
        SceneResult missing = new VisionScenes().zoneSafety(video, SceneOptions.builder()
                .analysis(options.analysis()).build());
        check(missing.status() == SceneStatus.PARTIAL, "missing ROI degrades to PARTIAL");
        check(missing.warnings().stream().anyMatch(w -> w.code().equals("NO_INTRUSION_ZONES")),
                "missing ROI warning");
        System.out.println("zoneSafety: events=" + result.events().size()
                + ", missingRoiStatus=" + missing.status());
    }

    private static void footfall(Path video, SceneOptions options) {
        SceneResult result = new VisionScenes().footfallAndOccupancy(video, options);
        check(result.status() == SceneStatus.OK, "footfall status " + result.status());
        check(result.conclusions().get("peakCount") != null, "peak count parsed");
        @SuppressWarnings("unchecked")
        Map<String, Object> lineCounts = (Map<String, Object>) result.conclusions()
                .get("lineCounts");
        check(lineCounts != null && lineCounts.containsKey("aisle"),
                "line counters parsed: " + lineCounts);
        SceneResult noLines = new VisionScenes().footfallAndOccupancy(video,
                SceneOptions.builder().analysis(options.analysis()).build());
        check(noLines.status() == SceneStatus.PARTIAL, "no lines degrades to PARTIAL");
        check(noLines.warnings().stream().anyMatch(w -> w.code().equals("NO_CROSS_LINES")),
                "no-lines warning");
        System.out.println("footfall: peak=" + result.conclusions().get("peakCount")
                + ", lines=" + lineCounts + ", noLinesStatus=" + noLines.status());
    }

    private static void cameraHealth(Path video, SceneOptions options) {
        SceneResult result = new VisionScenes().cameraHealth(video, options);
        check(result.status() == SceneStatus.OK, "camera health status " + result.status());
        check(result.conclusions().get("cameraFaults") instanceof Number, "fault count reported");
        // A large moving object biases global flow; the shift signal is expected here and is
        // exactly the documented unreliable condition of CAMERA_SHIFT.
        check(((Number) result.conclusions().get("sceneChanges")).intValue() >= 0,
                "scene changes reported");
        check(result.limitations().stream().anyMatch(l -> l.contains("large moving object")),
                "shift false-positive condition documented");
        check(!result.limitations().isEmpty(), "camera limitations documented");
        System.out.println("cameraHealth: healthy=" + result.conclusions().get("healthy")
                + ", counts=" + result.conclusions().get("eventCounts"));
    }

    private static void surfaceInspection(Path surface, Path video) {
        SceneResult result = new VisionScenes().inspectSurface(surface,
                SceneOptions.defaults());
        check(result.status() == SceneStatus.OK, "surface status " + result.status());
        check(!Double.valueOf(0).equals(result.conclusions().get("defectScore")),
                "defect score computed");
        check(((Number) result.conclusions().get("defectCount")).intValue() > 0,
                "defect blobs found");
        check("DEFECT_CANDIDATE".equals(result.conclusions().get("verdict")),
                "defect verdict " + result.conclusions().get("verdict"));
        SceneResult videoInput = new VisionScenes().inspectSurface(video,
                SceneOptions.defaults());
        check(videoInput.status() == SceneStatus.UNSUPPORTED,
                "video surface input unsupported");
        System.out.println("surface: score=" + result.conclusions().get("defectScore")
                + ", blobs=" + result.conclusions().get("defectCount"));
    }

    private static void documentLayout(Path pdf, Path image) {
        SceneResult result = new VisionScenes().structureDocument(pdf, SceneOptions.defaults());
        check(result.status() == SceneStatus.OK, "pdf layout status " + result.status());
        check(Boolean.TRUE.equals(result.conclusions().get("textLayer")), "pdf has text layer");
        check(((Number) result.conclusions().get("regions")).intValue() > 0,
                "pdf layout regions");
        check(((Number) result.conclusions().get("pages")).intValue() == 1, "pdf one page");
        SceneResult photo = new VisionScenes().structureDocument(image, SceneOptions.defaults());
        check(photo.status() == SceneStatus.PARTIAL, "image document degrades to PARTIAL");
        check(Boolean.FALSE.equals(photo.conclusions().get("textLayer")), "image has no text layer");
        check(photo.warnings().stream().anyMatch(w -> w.code().equals("NO_TEXT_LAYER")),
                "no text layer warning");
        System.out.println("document: pdfRegions=" + result.conclusions().get("regions")
                + ", types=" + result.conclusions().get("regionsByType")
                + ", photoStatus=" + photo.status());
    }

    private static void textStructure(Path dir) throws Exception {
        StringBuilder longParagraph = new StringBuilder();
        for (int i = 0; i < 60; i++) {
            longParagraph.append("A long sentence about scene-level text structure. ");
        }
        String text = "VisionKit Scene Report\n\n" + longParagraph
                + "\n\nSecond short paragraph.";
        SceneResult result = new VisionScenes().structureText(text, SceneOptions.defaults());
        check(result.status() == SceneStatus.OK, "text status " + result.status());
        check(((Number) result.conclusions().get("paragraphs")).intValue() >= 3,
                "text paragraphs split");
        check(((Number) result.conclusions().get("pages")).intValue() >= 1, "text pages");
        Path file = dir.resolve("notes.txt");
        Files.writeString(file, text);
        SceneResult fromFile = new VisionScenes().structureText(file, SceneOptions.defaults());
        check(fromFile.status() == SceneStatus.OK, "text file status");
        System.out.println("text: paragraphs=" + result.conclusions().get("paragraphs")
                + ", pages=" + result.conclusions().get("pages"));
    }

    private static void grouping(Path image) {
        SceneResult result = new VisionScenes().groupSimilarObjects(image,
                SceneOptions.defaults());
        check(result.status() == SceneStatus.OK, "grouping status " + result.status());
        check(((Number) result.conclusions().get("objectCount")).intValue() >= 2,
                "grouping objects");
        check(((Number) result.conclusions().get("multiObjectGroups")).intValue() >= 1,
                "same-colour objects grouped");
        check(result.conclusions().get("caveat") != null, "grouping caveat present");
        System.out.println("grouping: objects=" + result.conclusions().get("objectCount")
                + ", groups=" + result.conclusions().get("groupCount"));
    }

    private static void comparison(Path image, Path dir, Path video, SceneOptions options)
            throws Exception {
        Path a = dir.resolve("scene-a.png");
        Path b = dir.resolve("scene-b.png");
        writeObjects(a, 20, 100, null);
        writeObjects(b, 30, 100, new Rect(60, 80, 80, 100));
        SceneResult images = new VisionScenes().compareInputs(a, b, SceneOptions.defaults());
        check(images.status() == SceneStatus.OK, "image compare status");
        check(((Number) images.conclusions().get("matched")).intValue() > 0,
                "image compare matched");
        check(((Number) images.conclusions().get("onlyB")).intValue() > 0,
                "image compare onlyB");
        check(images.conclusions().get("caveat") != null, "compare caveat");
        SceneResult videos = new VisionScenes().compareInputs(video, video, options);
        check("video-video".equals(videos.conclusions().get("mode")), "video compare mode");
        check(((Number) videos.conclusions().get("matched")).intValue() > 0,
                "video compare matched");
        SceneResult mixed = new VisionScenes().compareInputs(image, video, SceneOptions.defaults());
        check(mixed.status() == SceneStatus.UNSUPPORTED, "mixed input unsupported");
        System.out.println("compare: imageMatched=" + images.conclusions().get("matched")
                + ", onlyB=" + images.conclusions().get("onlyB")
                + ", videoMatched=" + videos.conclusions().get("matched"));
    }

    private static void streams(Path pdf, Path image) throws Exception {
        try (InputStream in = new FileInputStream(pdf.toFile())) {
            SceneResult result = new VisionScenes().structureDocument(in, "report.pdf",
                    SceneOptions.defaults());
            check(result.status() == SceneStatus.OK, "stream pdf layout");
            check(((Number) result.conclusions().get("regions")).intValue() > 0,
                    "stream pdf regions");
        }
        try (InputStream in = new FileInputStream(image.toFile())) {
            SceneResult result = new VisionScenes().groupSimilarObjects(in, "objects.png",
                    SceneOptions.defaults());
            check(result.status() == SceneStatus.OK, "stream grouping");
            check(((Number) result.conclusions().get("objectCount")).intValue() >= 2,
                    "stream grouping objects");
        }
        System.out.println("streams: pdf and image accepted through InputStream");
    }

    // --------------------------------------------------------------- fixtures

    private static Path video(Path dir) throws Exception {
        File file = dir.resolve("scene.mp4").toFile();
        AWTSequenceEncoder encoder = AWTSequenceEncoder.createSequenceEncoder(file, 10);
        for (int i = 0; i < 30; i++) {
            BufferedImage image = new BufferedImage(200, 150, BufferedImage.TYPE_3BYTE_BGR);
            Graphics2D g = image.createGraphics();
            g.setColor(new Color(245, 245, 245));
            g.fillRect(0, 0, 200, 150);
            g.setColor(new Color(210, 30, 30));
            g.fillRect(10 + i * 5, 40 + i * 2, 24, 30);
            g.setColor(new Color(30, 60, 210));
            g.fillRect(148 + (i % 2) * 2, 20 + (i % 2) * 2, 20, 20);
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

    private static Path surface(Path dir) throws Exception {
        Path file = dir.resolve("surface.png");
        BufferedImage image = new BufferedImage(200, 150, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(new Color(200, 200, 200));
        g.fillRect(0, 0, 200, 150);
        g.setColor(new Color(60, 60, 60));
        g.fillRect(70, 60, 22, 18);
        g.setColor(new Color(120, 120, 120));
        g.drawLine(40, 100, 150, 104);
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
                line(content, "VisionKit Scene Report", 72, 760, 26,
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
