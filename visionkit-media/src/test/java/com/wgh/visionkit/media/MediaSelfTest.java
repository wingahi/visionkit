package com.wgh.visionkit.media;

import com.wgh.visionkit.api.ErrorCode;
import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.VisionException;
import com.wgh.visionkit.layout.LayoutAnalyzer;
import com.wgh.visionkit.layout.LayoutConfig;
import com.wgh.visionkit.layout.LayoutInput;
import com.wgh.visionkit.layout.LayoutResult;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.jcodec.api.awt.AWTSequenceEncoder;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Plain-JDK self checks for {@code visionkit-media}. Run with:
 * {@code java -cp target/classes:target/test-classes:<deps> com.wgh.visionkit.media.MediaSelfTest}.
 */
public final class MediaSelfTest {
    private static int checks;

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("visionkit-media-test");
        try {
            images(dir);
            video(dir);
            unsupportedCodecs(dir);
            cancellation(dir);
            pdf(dir);
            System.out.println(MediaCapabilities.describeTable());
            System.out.println("ALL MEDIA SELF-CHECKS PASSED (" + checks + " assertions)");
        } finally {
            deleteTree(dir);
        }
    }

    private static void images(Path dir) throws Exception {
        BufferedImage source = new BufferedImage(64, 48, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = source.createGraphics();
        g.setColor(new Color(10, 20, 30));
        g.fillRect(0, 0, 64, 48);
        g.setColor(new Color(200, 50, 50));
        g.fillRect(20, 12, 24, 20);
        g.dispose();

        Path png = dir.resolve("sample.png");
        ImageIO.write(source, "png", png.toFile());
        check(MediaInputs.detectType(png) == MediaType.IMAGE, "png detected as image");
        ImageFrame frame = MediaInputs.readImage(png);
        check(frame.width() == 64 && frame.height() == 48, "png dimensions");
        int center = frame.grayAt(30, 20);
        check(center > 60, "png red block has visible luma: " + center);

        Path jpeg = dir.resolve("sample.jpg");
        ImageIO.write(source, "jpg", jpeg.toFile());
        ImageFrame jpgFrame = MediaInputs.readImage(jpeg);
        check(jpgFrame.width() == 64 && jpgFrame.height() == 48, "jpeg dimensions");

        try (var in = Files.newInputStream(png)) {
            ImageFrame streamed = MediaInputs.readImage(in, "png-stream");
            check(streamed.width() == 64, "image through InputStream");
        }

        List<ImageFrame> sequence = MediaInputs.readImageSequence(png);
        check(sequence.size() == 1, "single image sequence has one frame");
        check(MediaInputs.probe(png).type() == MediaType.IMAGE, "probe image");
    }

    private static void video(Path dir) throws Exception {
        File mp4 = dir.resolve("moving-square.mp4").toFile();
        AWTSequenceEncoder encoder = AWTSequenceEncoder.createSequenceEncoder(mp4, 10);
        for (int i = 0; i < 12; i++) {
            encoder.encodeImage(syntheticFrame(i));
        }
        encoder.finish();

        MediaInfo info = MediaInputs.probe(mp4.toPath());
        check(info.type() == MediaType.VIDEO, "mp4 detected as video");
        check(info.decodable(), "mp4 is decodable: " + info.detail());
        check(info.width() == 160 && info.height() == 120,
                "mp4 dimensions " + info.width() + "x" + info.height());
        check(Math.abs(info.fps() - 10.0) < 0.01, "mp4 fps " + info.fps());
        check(info.totalFrames() == 12, "mp4 frame count " + info.totalFrames());

        int frames = 0;
        long checksum = 0;
        try (VideoFrameSequence sequence = MediaInputs.openVideo(mp4.toPath(),
                new VideoSourceConfig(Integer.MAX_VALUE, 1, null))) {
            check(sequence.container().contains("mp4"), "container " + sequence.container());
            check(sequence.codec().equals("H264"), "codec " + sequence.codec());
            while (sequence.next()) {
                ImageFrame frame = sequence.current();
                check(frame.format() == com.wgh.visionkit.api.PixelFormat.GRAY8, "gray8");
                checksum += frame.grayAt(80, 60);
                frames++;
            }
        }
        check(frames == 12, "decoded all frames: " + frames);
        check(checksum > 0, "decoded frames carry luma");

        int sampled = 0;
        try (VideoFrameSequence sequence = MediaInputs.openVideo(mp4.toPath(),
                new VideoSourceConfig(Integer.MAX_VALUE, 2, null))) {
            while (sequence.next()) {
                sampled++;
            }
        }
        check(sampled == 6, "sampleRate=2 emits 6 frames: " + sampled);

        int limited = 0;
        try (VideoFrameSequence sequence = MediaInputs.openVideo(mp4.toPath(),
                new VideoSourceConfig(3, 1, null))) {
            while (sequence.next()) {
                limited++;
            }
        }
        check(limited == 3, "maxFrames=3 emits 3 frames: " + limited);

        try (var in = Files.newInputStream(mp4.toPath());
             VideoFrameSequence sequence = MediaInputs.openVideo(in, "stream.mp4",
                     new VideoSourceConfig(Integer.MAX_VALUE, 1, null))) {
            int streamed = 0;
            while (sequence.next()) {
                check(sequence.current().width() == 160, "streamed frame width");
                streamed++;
            }
            check(streamed == 12, "InputStream video emits 12 frames: " + streamed);
        }
    }

    private static void unsupportedCodecs(Path dir) throws Exception {
        byte[] base = Files.readAllBytes(dir.resolve("moving-square.mp4"));
        for (String tag : List.of("hvc1", "av01", "mp4v")) {
            byte[] patched = base.clone();
            for (int i = 0; i + 4 <= patched.length; i++) {
                if (patched[i] == 'a' && patched[i + 1] == 'v' && patched[i + 2] == 'c'
                        && patched[i + 3] == '1') {
                    for (int k = 0; k < 4; k++) {
                        patched[i + k] = (byte) tag.charAt(k);
                    }
                }
            }
            Path file = dir.resolve("unsupported-" + tag + ".mp4");
            Files.write(file, patched);
            try {
                MediaInputs.openVideo(file, VideoSourceConfig.defaults());
                fail("expected UNSUPPORTED_FORMAT for " + tag);
            } catch (VisionException e) {
                check(e.code() == ErrorCode.UNSUPPORTED_FORMAT,
                        "unsupported " + tag + " code is " + e.code());
                check(e.context().containsKey("codec"), "unsupported " + tag + " names codec");
                check(String.valueOf(e.context().get("codec")).equals(tag),
                        "context codec is " + tag);
                check(e.getMessage().contains("unsupported video codec"),
                        "message explains codec rejection: " + e.getMessage());
            }
        }
    }

    private static void cancellation(Path dir) throws Exception {
        AtomicInteger emitted = new AtomicInteger();
        try (VideoFrameSequence sequence = MediaInputs.openVideo(
                dir.resolve("moving-square.mp4"),
                new VideoSourceConfig(Integer.MAX_VALUE, 1,
                        () -> emitted.get() >= 2))) {
            while (sequence.next()) {
                emitted.incrementAndGet();
            }
            check(sequence.cancelled(), "cancellation flag set");
            check(emitted.get() == 2, "cancelled after 2 frames: " + emitted.get());
        }
        try {
            try (VideoFrameSequence sequence = MediaInputs.openVideo(
                    dir.resolve("moving-square.mp4"),
                    new VideoSourceConfig(Integer.MAX_VALUE, 1, null))) {
                sequence.current();
                fail("current() before next() must fail");
            }
        } catch (VisionException e) {
            check(e.code() == ErrorCode.STATE_NOT_INITIALIZED,
                    "current before next is STATE_NOT_INITIALIZED: " + e.code());
        }
    }

    private static void pdf(Path dir) throws Exception {
        File pdfFile = dir.resolve("layout.pdf").toFile();
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                writeLine(content, "VisionKit Layout Report", 72, 760, 24,
                        Standard14Fonts.FontName.HELVETICA_BOLD);
                writeLine(content, "This paragraph describes the foreground module.", 72, 700, 11,
                        Standard14Fonts.FontName.HELVETICA);
                writeLine(content, "The second line keeps the paragraph readable.", 72, 684, 11,
                        Standard14Fonts.FontName.HELVETICA);
                writeLine(content, "End of page.", 72, 640, 11,
                        Standard14Fonts.FontName.HELVETICA);
            }
            document.save(pdfFile);
        }
        check(MediaInputs.detectType(pdfFile.toPath()) == MediaType.PDF, "pdf detected");
        MediaInfo info = MediaInputs.probe(pdfFile.toPath());
        check(info.type() == MediaType.PDF && info.totalFrames() == 1, "pdf probe page count");
        try (PdfDocumentSource pdf = MediaInputs.openPdf(pdfFile.toPath())) {
            check(pdf.pageCount() == 1, "pdf page count");
            LayoutInput input = pdf.layoutInput(0);
            check(!input.textBlocks().isEmpty(), "pdf text layer yields blocks");
            LayoutResult layout = new LayoutAnalyzer().analyze(input, LayoutConfig.defaults());
            check(!layout.pages().isEmpty(), "pdf layout has pages");
            check(!layout.pages().get(0).regions().isEmpty(), "pdf layout has regions");
            ImageFrame rendered = pdf.renderPage(0, 96f);
            check(rendered.width() > 700 && rendered.height() > 1000,
                    "pdf raster " + rendered.width() + "x" + rendered.height());
        }
        try (var in = Files.newInputStream(pdfFile.toPath());
             PdfDocumentSource pdf = MediaInputs.openPdf(in, "layout.pdf")) {
            check(pdf.pageCount() == 1, "pdf through InputStream");
        }
    }

    private static void writeLine(PDPageContentStream content, String text, float x, float y,
                                  float size, Standard14Fonts.FontName font) throws Exception {
        content.beginText();
        content.setFont(new PDType1Font(font), size);
        content.newLineAtOffset(x, y);
        content.showText(text);
        content.endText();
    }

    private static BufferedImage syntheticFrame(int index) {
        BufferedImage image = new BufferedImage(160, 120, BufferedImage.TYPE_3BYTE_BGR);
        Graphics2D g = image.createGraphics();
        g.setColor(new Color(25, 25, 25));
        g.fillRect(0, 0, 160, 120);
        g.setColor(new Color(230, 230, 230));
        g.fillRect(0, 100, 160, 20);
        g.setColor(new Color(220, 40, 40));
        g.fillRect(10 + index * 10, 40, 30, 30);
        g.dispose();
        return image;
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            fail(message);
        }
    }

    private static void fail(String message) {
        throw new AssertionError(message);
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
