package com.wgh.visionkit.opencv;

import com.wgh.visionkit.api.BackendInfo;
import com.wgh.visionkit.segmentation.ForegroundSegmenter;
import com.wgh.visionkit.segmentation.Mog2Config;
import com.wgh.visionkit.spi.ForegroundBackend;

/**
 * Optional OpenCV foreground backend.
 *
 * <p>OpenCV is accessed reflectively so this module compiles and loads without
 * OpenCV on the classpath; {@link #isAvailable()} wins only when the Java
 * bindings and their native library can actually be initialised.</p>
 */
public final class OpenCvBackend implements ForegroundBackend {

    @Override
    public String name() {
        return "opencv";
    }

    @Override
    public boolean isAvailable() {
        try {
            Class<?> core = Class.forName("org.opencv.core.Core");
            core.getField("VERSION").get(null);
            Class.forName("org.opencv.video.BackgroundSubtractorMOG2");
            Class.forName("org.opencv.imgproc.Imgproc");
            Class.forName("org.opencv.core.Mat");
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    public BackendInfo info() {
        String version = "unknown";
        try {
            Class<?> core = Class.forName("org.opencv.core.Core");
            version = String.valueOf(core.getField("VERSION").get(null));
        } catch (Throwable ignored) {
            // version stays unknown; availability is reported separately
        }
        return new BackendInfo("opencv", version, true);
    }

    @Override
    public ForegroundSegmenter newSegmenter(Mog2Config config) {
        return new OpenCvForegroundSegmenter(config);
    }
}
