package com.wgh.visionkit.opencv;

import com.wgh.visionkit.api.BackendInfo;
import com.wgh.visionkit.api.ErrorCode;
import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.InvalidImageException;
import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.api.Mask;
import com.wgh.visionkit.api.PixelFormat;
import com.wgh.visionkit.api.Point2D;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.api.ResourceLimitException;
import com.wgh.visionkit.api.StateException;
import com.wgh.visionkit.api.VisionException;
import com.wgh.visionkit.image.ConnectedComponents;
import com.wgh.visionkit.image.ImageOps;
import com.wgh.visionkit.image.Morphology;
import com.wgh.visionkit.segmentation.Blob;
import com.wgh.visionkit.segmentation.ForegroundSegmenter;
import com.wgh.visionkit.segmentation.Mog2Config;
import com.wgh.visionkit.segmentation.SegmentationResult;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Foreground segmentation backed by OpenCV's MOG2 subtractor. The background
 * model runs in OpenCV; morphology and blob extraction fall back to the core
 * implementation when the corresponding OpenCV calls are unavailable.
 */
public final class OpenCvForegroundSegmenter implements ForegroundSegmenter {
    private static final int MAX_BLOBS = 10_000;

    private final Mog2Config config;
    private final String version;
    private boolean closed;
    private int width = -1;
    private int height = -1;
    private Class<?> matClass;
    private int cv8u;
    private Object subtractor;
    private Object maskMat;
    private Method applyMethod;
    private Method putBytes;
    private Method getBytes;

    public OpenCvForegroundSegmenter(Mog2Config config) {
        if (config == null) {
            throw new InvalidInputException("config is null");
        }
        this.config = config;
        this.version = readVersion();
    }

    @Override
    public SegmentationResult update(ImageFrame frame) {
        ensureOpen();
        if (frame == null) {
            throw new InvalidImageException("frame is null");
        }
        if (width > 0 && (frame.width() != width || frame.height() != height)) {
            throw new InvalidImageException("frame size changed from " + width + "x" + height);
        }
        try {
            ensureInitialized(frame.width(), frame.height());
            ImageFrame grayFrame = frame.format() == PixelFormat.GRAY8 ? frame : ImageOps.gray(frame);
            Object imageMat = newMat(height, width, cv8u);
            try {
                byte[] pixels = new byte[width * height];
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        pixels[y * width + x] = (byte) grayFrame.grayAt(x, y);
                    }
                }
                putBytes.invoke(imageMat, height, width, pixels);
                applyMethod.invoke(subtractor, imageMat, maskMat);
                byte[] rawMask = new byte[width * height];
                getBytes.invoke(maskMat, height, width, rawMask);
                Mask foreground = new Mask(width, height);
                for (int i = 0; i < rawMask.length; i++) {
                    if (rawMask[i] != 0) {
                        foreground.set(i % width, i / width, true);
                    }
                }
                foreground = Morphology.open(foreground, 1);
                foreground = Morphology.close(foreground, 1);
                List<Blob> blobs = blobs(foreground);
                float sceneChange = foreground.count() / (float) (width * height);
                return new SegmentationResult(foreground, blobs, sceneChange,
                        new BackendInfo("opencv", version, true));
            } finally {
                release(imageMat);
            }
        } catch (VisionException e) {
            throw e;
        } catch (Throwable t) {
            throw failure(t);
        }
    }

    private void ensureInitialized(int frameWidth, int frameHeight) throws Exception {
        if (subtractor != null) {
            return;
        }
        ClassLoader loader = OpenCvForegroundSegmenter.class.getClassLoader();
        matClass = Class.forName("org.opencv.core.Mat", true, loader);
        Class<?> cvType = Class.forName("org.opencv.core.CvType", true, loader);
        cv8u = cvType.getField("CV_8UC1").getInt(null);
        Class<?> video = Class.forName("org.opencv.video.Video", true, loader);
        Object created = video.getMethod("createBackgroundSubtractorMOG2",
                        int.class, double.class, boolean.class)
                .invoke(null, config.history(), (double) config.varThreshold(), config.detectShadows());
        if (created == null) {
            throw new IllegalStateException("createBackgroundSubtractorMOG2 returned null");
        }
        subtractor = created;
        maskMat = newMat(frameHeight, frameWidth, cv8u);
        applyMethod = subtractor.getClass().getMethod("apply", matClass, matClass);
        putBytes = matClass.getMethod("put", int.class, int.class, byte[].class);
        getBytes = matClass.getMethod("get", int.class, int.class, byte[].class);
        width = frameWidth;
        height = frameHeight;
    }

    private Object newMat(int rows, int cols, int type) throws Exception {
        return matClass.getConstructor(int.class, int.class, int.class)
                .newInstance(rows, cols, type);
    }

    private List<Blob> blobs(Mask foreground) {
        try {
            List<Blob> viaOpenCv = openCvBlobs(foreground);
            if (viaOpenCv != null) {
                return viaOpenCv;
            }
        } catch (Throwable ignored) {
            // fall through to the pure-Java implementation
        }
        return ConnectedComponents.label(foreground, config.minBlobArea(), MAX_BLOBS);
    }

    private List<Blob> openCvBlobs(Mask mask) throws Exception {
        ClassLoader loader = OpenCvForegroundSegmenter.class.getClassLoader();
        Class<?> imgproc = Class.forName("org.opencv.imgproc.Imgproc", true, loader);

        Object source = newMat(mask.height(), mask.width(), cv8u);
        Object labels = matClass.getConstructor().newInstance();
        Object stats = matClass.getConstructor().newInstance();
        Object centroids = matClass.getConstructor().newInstance();
        try {
            byte[] pixels = new byte[mask.width() * mask.height()];
            byte[] data = mask.toByteArray();
            for (int i = 0; i < data.length; i++) {
                pixels[i] = data[i];
            }
            putBytes.invoke(source, mask.height(), mask.width(), pixels);
            Method connected = imgproc.getMethod("connectedComponentsWithStats",
                    matClass, matClass, matClass, matClass);
            int count = (Integer) connected.invoke(null, source, labels, stats, centroids);
            Method getInts = matClass.getMethod("get", int.class, int.class, int[].class);
            Method getDoubles = matClass.getMethod("get", int.class, int.class, double[].class);
            int[] row = new int[5];
            double[] centre = new double[2];
            List<Blob> blobs = new ArrayList<>();
            for (int i = 1; i < count; i++) {
                getInts.invoke(stats, i, 0, row);
                int area = row[4];
                if (area < config.minBlobArea()) {
                    continue;
                }
                getDoubles.invoke(centroids, i, 0, centre);
                blobs.add(new Blob(new Rect(row[0], row[1], row[0] + row[2], row[1] + row[3]),
                        area, new Point2D((float) centre[0], (float) centre[1])));
            }
            if (blobs.size() > MAX_BLOBS) {
                throw new ResourceLimitException(
                        "connected component count " + blobs.size() + " exceeds " + MAX_BLOBS);
            }
            blobs.sort(Comparator.comparingInt(Blob::area).reversed());
            return blobs;
        } finally {
            release(source);
            release(labels);
            release(stats);
            release(centroids);
        }
    }

    @Override
    public void reset() {
        ensureOpen();
        release(maskMat);
        maskMat = null;
        release(subtractor);
        subtractor = null;
        width = -1;
        height = -1;
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        release(maskMat);
        maskMat = null;
        release(subtractor);
        subtractor = null;
    }

    private void ensureOpen() {
        if (closed) {
            throw new StateException(ErrorCode.STATE_CLOSED, "segmenter is closed");
        }
    }

    private static void release(Object mat) {
        if (mat == null) {
            return;
        }
        try {
            mat.getClass().getMethod("release").invoke(mat);
        } catch (Throwable ignored) {
            // best effort; Mat may already be released
        }
    }

    private static String readVersion() {
        try {
            Class<?> core = Class.forName("org.opencv.core.Core");
            return String.valueOf(core.getField("VERSION").get(null));
        } catch (Throwable t) {
            return "unknown";
        }
    }

    private static VisionException failure(Throwable error) {
        Throwable cause = error;
        if (error instanceof InvocationTargetException invocation && invocation.getCause() != null) {
            cause = invocation.getCause();
        }
        return new VisionException(ErrorCode.OPTIONAL_BACKEND_FAILED,
                "OpenCV foreground backend failed: " + cause,
                Map.of("backend", "opencv"), true, cause);
    }
}
