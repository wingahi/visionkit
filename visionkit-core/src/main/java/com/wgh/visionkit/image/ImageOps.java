package com.wgh.visionkit.image;

import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.InvalidImageException;
import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.api.PixelFormat;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.api.ResizeMode;

import java.nio.ByteBuffer;

public final class ImageOps {
    private ImageOps() {
    }

    public static ImageFrame copy(ImageFrame src) {
        int bytes = src.strideBytes() * src.height();
        ByteBuffer dst = ByteBuffer.allocate(bytes);
        ByteBuffer srcBuf = src.buffer();
        dst.put(srcBuf);
        dst.flip();
        return ImageFrame.wrap(src.width(), src.height(), src.strideBytes(), src.format(),
                dst, src.frameId(), src.timestampNanos());
    }

    public static ImageFrame gray(ImageFrame src) {
        return convert(src, PixelFormat.GRAY8);
    }

    /** 256-bin gray histogram of {@code src}. */
    public static int[] histogram(ImageFrame src) {
        if (src == null) {
            throw new InvalidInputException("src is null");
        }
        int[] bins = new int[256];
        for (int y = 0; y < src.height(); y++) {
            for (int x = 0; x < src.width(); x++) {
                bins[src.grayAt(x, y)]++;
            }
        }
        return bins;
    }

    public static ImageFrame convert(ImageFrame src, PixelFormat target) {
        if (src == null || target == null) {
            throw new InvalidInputException("src/target is null");
        }
        int bpp = target.bytesPerPixel();
        int stride = src.width() * bpp;
        ByteBuffer out = ByteBuffer.allocate(stride * src.height());
        for (int y = 0; y < src.height(); y++) {
            int row = y * stride;
            for (int x = 0; x < src.width(); x++) {
                int rgb = src.rgbAt(x, y);
                int gray = src.grayAt(x, y);
                int index = row + x * bpp;
                switch (target) {
                    case GRAY8 -> out.put(index, (byte) gray);
                    case RGB24 -> {
                        out.put(index, (byte) ((rgb >> 16) & 0xFF));
                        out.put(index + 1, (byte) ((rgb >> 8) & 0xFF));
                        out.put(index + 2, (byte) (rgb & 0xFF));
                    }
                    case BGR24 -> {
                        out.put(index, (byte) (rgb & 0xFF));
                        out.put(index + 1, (byte) ((rgb >> 8) & 0xFF));
                        out.put(index + 2, (byte) ((rgb >> 16) & 0xFF));
                    }
                    case ARGB32 -> {
                        int argb = 0xFF000000 | rgb;
                        out.putInt(index, argb);
                    }
                }
            }
        }
        return ImageFrame.wrap(src.width(), src.height(), stride, target, out,
                src.frameId(), src.timestampNanos());
    }

    public static ImageFrame roi(ImageFrame src, Rect rect) {
        if (src == null || rect == null) {
            throw new InvalidInputException("src/rect is null");
        }
        int x1 = Math.max(0, (int) Math.floor(rect.x1()));
        int y1 = Math.max(0, (int) Math.floor(rect.y1()));
        int x2 = Math.min(src.width(), (int) Math.ceil(rect.x2()));
        int y2 = Math.min(src.height(), (int) Math.ceil(rect.y2()));
        if (x2 <= x1 || y2 <= y1) {
            throw new InvalidImageException("ROI is empty after clipping");
        }
        int w = x2 - x1;
        int h = y2 - y1;
        int bpp = src.format().bytesPerPixel();
        int stride = w * bpp;
        ByteBuffer out = ByteBuffer.allocate(stride * h);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int rgb = src.rgbAt(x1 + x, y1 + y);
                int gray = src.grayAt(x1 + x, y1 + y);
                put(out, y * stride + x * bpp, src.format(), rgb, gray);
            }
        }
        return ImageFrame.wrap(w, h, stride, src.format(), out,
                src.frameId(), src.timestampNanos());
    }

    public static ImageFrame resize(ImageFrame src, int width, int height, ResizeMode mode) {
        if (src == null || mode == null) {
            throw new InvalidInputException("src/mode is null");
        }
        if (width <= 0 || height <= 0) {
            throw new InvalidInputException("target size must be positive");
        }
        int bpp = src.format().bytesPerPixel();
        int stride = width * bpp;
        ByteBuffer out = ByteBuffer.allocate(stride * height);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int rgb;
                int gray;
                if (mode == ResizeMode.NEAREST) {
                    int sx = Math.min(src.width() - 1, x * src.width() / width);
                    int sy = Math.min(src.height() - 1, y * src.height() / height);
                    rgb = src.rgbAt(sx, sy);
                    gray = src.grayAt(sx, sy);
                } else {
                    float fx = (x + 0.5f) * src.width() / width - 0.5f;
                    float fy = (y + 0.5f) * src.height() / height - 0.5f;
                    int x0 = Math.max(0, Math.min(src.width() - 1, (int) Math.floor(fx)));
                    int y0 = Math.max(0, Math.min(src.height() - 1, (int) Math.floor(fy)));
                    int x1 = Math.min(src.width() - 1, x0 + 1);
                    int y1 = Math.min(src.height() - 1, y0 + 1);
                    float tx = Math.max(0f, Math.min(1f, fx - x0));
                    float ty = Math.max(0f, Math.min(1f, fy - y0));
                    int c00 = src.rgbAt(x0, y0);
                    int c10 = src.rgbAt(x1, y0);
                    int c01 = src.rgbAt(x0, y1);
                    int c11 = src.rgbAt(x1, y1);
                    int r = lerp(lerp((c00 >> 16) & 0xFF, (c10 >> 16) & 0xFF, tx),
                            lerp((c01 >> 16) & 0xFF, (c11 >> 16) & 0xFF, tx), ty);
                    int g = lerp(lerp((c00 >> 8) & 0xFF, (c10 >> 8) & 0xFF, tx),
                            lerp((c01 >> 8) & 0xFF, (c11 >> 8) & 0xFF, tx), ty);
                    int b = lerp(lerp(c00 & 0xFF, c10 & 0xFF, tx),
                            lerp(c01 & 0xFF, c11 & 0xFF, tx), ty);
                    rgb = (r << 16) | (g << 8) | b;
                    gray = (int) Math.round(0.299 * r + 0.587 * g + 0.114 * b);
                }
                put(out, y * stride + x * bpp, src.format(), rgb, gray);
            }
        }
        return ImageFrame.wrap(width, height, stride, src.format(), out,
                src.frameId(), src.timestampNanos());
    }

    private static int lerp(int a, int b, float t) {
        return Math.round(a + (b - a) * t);
    }

    private static void put(ByteBuffer out, int index, PixelFormat format, int rgb, int gray) {
        switch (format) {
            case GRAY8 -> out.put(index, (byte) gray);
            case RGB24 -> {
                out.put(index, (byte) ((rgb >> 16) & 0xFF));
                out.put(index + 1, (byte) ((rgb >> 8) & 0xFF));
                out.put(index + 2, (byte) (rgb & 0xFF));
            }
            case BGR24 -> {
                out.put(index, (byte) (rgb & 0xFF));
                out.put(index + 1, (byte) ((rgb >> 8) & 0xFF));
                out.put(index + 2, (byte) ((rgb >> 16) & 0xFF));
            }
            case ARGB32 -> out.putInt(index, 0xFF000000 | rgb);
        }
    }
}
