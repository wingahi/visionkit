package com.wgh.visionkit.opencv;

import com.wgh.visionkit.api.BackendPolicy;
import com.wgh.visionkit.api.ErrorCode;
import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.PixelFormat;
import com.wgh.visionkit.api.VisionException;
import com.wgh.visionkit.segmentation.ForegroundSegmenter;
import com.wgh.visionkit.segmentation.Mog2Config;
import com.wgh.visionkit.segmentation.Mog2ForegroundSegmenter;
import com.wgh.visionkit.segmentation.SegmentationResult;
import com.wgh.visionkit.spi.VisionBackends;

import java.nio.ByteBuffer;

/** Self checks for the optional OpenCV backend. */
public final class OpenCvSelfTest {
    private static int checks;

    private OpenCvSelfTest() {
    }

    public static void main(String[] args) {
        OpenCvBackend backend = new OpenCvBackend();
        check("opencv".equals(backend.name()), "backend name");
        check("opencv".equals(backend.info().name()), "backend info");
        check(backend.info().nativeBackend(), "opencv is native");
        Mog2Config config = Mog2Config.defaults();
        ImageFrame frame = grayFrame(32, 32, 50);

        if (!backend.isAvailable()) {
            expect(ErrorCode.OPTIONAL_BACKEND_MISSING,
                    () -> VisionBackends.newForegroundSegmenter(BackendPolicy.REQUIRE_NATIVE, config));
            ForegroundSegmenter fallback = VisionBackends.newForegroundSegmenter(
                    BackendPolicy.PREFER_NATIVE, config);
            check(fallback instanceof Mog2ForegroundSegmenter, "prefer native falls back");
            OpenCvForegroundSegmenter direct = new OpenCvForegroundSegmenter(config);
            expect(ErrorCode.OPTIONAL_BACKEND_FAILED, () -> direct.update(frame));
            check(VisionBackends.registry().failures().containsKey("opencv"),
                    "registry records unavailable opencv");
        } else {
            ForegroundSegmenter segmenter = VisionBackends.newForegroundSegmenter(
                    BackendPolicy.REQUIRE_NATIVE, config);
            SegmentationResult result = null;
            for (int i = 0; i < 5; i++) {
                result = segmenter.update(frame);
            }
            check(result != null && "opencv".equals(result.backend().name()),
                    "opencv backend used");
            segmenter.close();
        }
        System.out.println("OPENCV SELF-CHECKS PASSED (" + checks + " assertions)");
    }

    private static ImageFrame grayFrame(int width, int height, int value) {
        ByteBuffer buffer = ByteBuffer.allocate(width * height);
        for (int i = 0; i < buffer.capacity(); i++) {
            buffer.put(i, (byte) value);
        }
        return ImageFrame.wrap(width, height, width, PixelFormat.GRAY8, buffer, 0, 0);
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
