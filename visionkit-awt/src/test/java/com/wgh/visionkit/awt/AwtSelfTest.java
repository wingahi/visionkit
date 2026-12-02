package com.wgh.visionkit.awt;

import com.wgh.visionkit.api.ErrorCode;
import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.PixelFormat;
import com.wgh.visionkit.api.VisionException;

import java.awt.image.BufferedImage;
import java.awt.image.WritableRaster;

/** Self checks for the optional AWT adapter. */
public final class AwtSelfTest {
    private static int checks;

    private AwtSelfTest() {
    }

    public static void main(String[] args) {
        BufferedImage rgb = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
        rgb.setRGB(1, 1, 0xFF336699);
        ImageFrame frame = AwtImageFrames.toImageFrame(rgb, 3L, 42L);
        check(frame.format() == PixelFormat.ARGB32, "rgb converts to ARGB32");
        check(frame.rgbAt(1, 1) == 0x336699, "rgb pixel preserved");
        check(frame.frameId() == 3L && frame.timestampNanos() == 42L, "metadata preserved");
        BufferedImage back = AwtImageFrames.toBufferedImage(frame);
        check((back.getRGB(1, 1) & 0xFFFFFF) == 0x336699, "rgb round trip");

        BufferedImage gray = new BufferedImage(4, 4, BufferedImage.TYPE_BYTE_GRAY);
        WritableRaster grayRaster = gray.getRaster();
        grayRaster.setSample(2, 2, 0, 200);
        ImageFrame grayFrame = AwtImageFrames.toImageFrame(gray);
        check(grayFrame.format() == PixelFormat.GRAY8, "gray format");
        check(grayFrame.grayAt(2, 2) == 200, "gray value");
        BufferedImage grayBack = AwtImageFrames.toBufferedImage(grayFrame);
        check(grayBack.getRaster().getSample(2, 2, 0) == 200, "gray round trip");

        BufferedImage bgr = new BufferedImage(4, 4, BufferedImage.TYPE_3BYTE_BGR);
        bgr.setRGB(0, 0, 0xFF102030);
        ImageFrame bgrFrame = AwtImageFrames.toImageFrame(bgr);
        check(bgrFrame.format() == PixelFormat.BGR24, "bgr format");
        check(bgrFrame.rgbAt(0, 0) == 0x102030, "bgr pixel");
        BufferedImage bgrBack = AwtImageFrames.toBufferedImage(bgrFrame);
        check((bgrBack.getRGB(0, 0) & 0xFFFFFF) == 0x102030, "bgr round trip");

        expect(ErrorCode.INVALID_INPUT, () -> AwtImageFrames.toImageFrame(null));
        expect(ErrorCode.INVALID_INPUT, () -> AwtImageFrames.toBufferedImage(null));
        System.out.println("AWT SELF-CHECKS PASSED (" + checks + " assertions)");
    }

    private static void expect(ErrorCode code, Runnable action) {
        try {
            action.run();
            throw new AssertionError("expected " + code);
        } catch (VisionException e) {
            check(e.code() == code, "expected " + code + " got " + e.code());
        }
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
