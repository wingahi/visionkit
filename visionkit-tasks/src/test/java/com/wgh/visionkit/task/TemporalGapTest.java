package com.wgh.visionkit.task;

import org.jcodec.api.awt.AWTSequenceEncoder;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Measures frame-aligned video comparison: A has an object that disappears,
 * B has an object that appears. Expects one REMOVED and one ADDED region.
 */
public final class TemporalGapTest {
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("visionkit-temporal");
        try {
            Path a = video(dir.resolve("a.mp4").toFile(), 6, 15, true);
            Path b = video(dir.resolve("b.mp4").toFile(), 12, 24, false);
            AnalysisOptions options = AnalysisOptions.builder()
                    .maxFrames(24)
                    .sampleRate(1)
                    .build();
            TemporalCompareResult result = new VisionAnalyzer()
                    .compareVideosAligned(a, b, options);
            boolean added = result.changes().stream()
                    .anyMatch(c -> c.kind().equals("ADDED"));
            boolean removed = result.changes().stream()
                    .anyMatch(c -> c.kind().equals("REMOVED"));
            System.out.println("TEMPORAL: ticks=" + result.ticks()
                    + " changes=" + result.changes().size()
                    + " added=" + added + " removed=" + removed
                    + " counts=" + result.counts());
            for (TemporalCompareResult.RegionChange change : result.changes()) {
                System.out.println("  " + change.kind() + " cell=" + change.cellX() + ","
                        + change.cellY() + " ticks=" + change.startTick() + ".."
                        + change.endTick() + " counts=" + change.countA() + "->"
                        + change.countB());
            }
            check(result.ticks() == 24, "all frames aligned");
            check(added, "appearing object reported as ADDED");
            check(removed, "disappearing object reported as REMOVED");
            System.out.println("TEMPORAL SELF-CHECKS PASSED");
        } finally {
            delete(dir);
        }
    }

    private static Path video(File file, int visibleFrom, int visibleTo,
                              boolean moveRight) throws Exception {
        AWTSequenceEncoder encoder = AWTSequenceEncoder.createSequenceEncoder(file, 10);
        for (int i = 0; i < 24; i++) {
            BufferedImage image = new BufferedImage(120, 100, BufferedImage.TYPE_3BYTE_BGR);
            Graphics2D g = image.createGraphics();
            g.setColor(new Color(230, 230, 230));
            g.fillRect(0, 0, 120, 100);
            if (i >= visibleFrom && i < visibleTo) {
                int x = moveRight ? 20 + 2 * (i - visibleFrom)
                        : 90 - 2 * (i - visibleFrom);
                g.setColor(new Color(210, 30, 30));
                g.fillRect(x, 35, 22, 24);
            }
            g.dispose();
            encoder.encodeImage(image);
        }
        encoder.finish();
        return file.toPath();
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void delete(Path dir) throws Exception {
        try (var stream = Files.walk(dir)) {
            stream.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (Exception ignored) {
                    // best effort
                }
            });
        }
    }
}
