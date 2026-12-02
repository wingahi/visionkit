package com.wgh.visionkit.awt;

import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.api.PixelFormat;

import java.awt.image.BufferedImage;
import java.awt.image.Raster;
import java.awt.image.WritableRaster;
import java.nio.ByteBuffer;

/**
 * Adapter between {@link BufferedImage} and the raw-pixel {@link ImageFrame}.
 *
 * <p>Gray and BGR rasters are copied band by band; all other image types are
 * normalised to ARGB32 through {@link BufferedImage#getRGB(int, int)}. The
 * adapter only touches {@code java.desktop}; the core module never depends on
 * it.</p>
 */
public final class AwtImageFrames {
    private AwtImageFrames() {
    }

    public static ImageFrame toImageFrame(BufferedImage image) {
        return toImageFrame(image, 0L, 0L);
    }

    public static ImageFrame toImageFrame(BufferedImage image, long frameId, long timestampNanos) {
        if (image == null) {
            throw new InvalidInputException("image is null");
        }
        int width = image.getWidth();
        int height = image.getHeight();
        if (image.getType() == BufferedImage.TYPE_BYTE_GRAY) {
            Raster raster = image.getRaster();
            ByteBuffer buffer = ByteBuffer.allocate(width * height);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    buffer.put(y * width + x, (byte) raster.getSample(x, y, 0));
                }
            }
            return ImageFrame.wrap(width, height, width, PixelFormat.GRAY8,
                    buffer, frameId, timestampNanos);
        }
        if (image.getType() == BufferedImage.TYPE_3BYTE_BGR) {
            int stride = width * 3;
            ByteBuffer buffer = ByteBuffer.allocate(stride * height);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int rgb = image.getRGB(x, y);
                    int index = y * stride + x * 3;
                    buffer.put(index, (byte) (rgb & 0xFF));
                    buffer.put(index + 1, (byte) ((rgb >> 8) & 0xFF));
                    buffer.put(index + 2, (byte) ((rgb >> 16) & 0xFF));
                }
            }
            return ImageFrame.wrap(width, height, stride, PixelFormat.BGR24,
                    buffer, frameId, timestampNanos);
        }
        int stride = width * 4;
        ByteBuffer buffer = ByteBuffer.allocate(stride * height);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                buffer.putInt(y * stride + x * 4, image.getRGB(x, y));
            }
        }
        return ImageFrame.wrap(width, height, stride, PixelFormat.ARGB32,
                buffer, frameId, timestampNanos);
    }

    public static BufferedImage toBufferedImage(ImageFrame frame) {
        if (frame == null) {
            throw new InvalidInputException("frame is null");
        }
        int width = frame.width();
        int height = frame.height();
        switch (frame.format()) {
            case GRAY8 -> {
                BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY);
                WritableRaster raster = image.getRaster();
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        raster.setSample(x, y, 0, frame.grayAt(x, y));
                    }
                }
                return image;
            }
            case BGR24 -> {
                BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_3BYTE_BGR);
                WritableRaster raster = image.getRaster();
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        int rgb = frame.rgbAt(x, y);
                        raster.setSample(x, y, 0, (rgb >> 16) & 0xFF);
                        raster.setSample(x, y, 1, (rgb >> 8) & 0xFF);
                        raster.setSample(x, y, 2, rgb & 0xFF);
                    }
                }
                return image;
            }
            case RGB24 -> {
                BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        image.setRGB(x, y, 0xFF000000 | frame.rgbAt(x, y));
                    }
                }
                return image;
            }
            case ARGB32 -> {
                BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
                ByteBuffer buffer = frame.buffer();
                int stride = frame.strideBytes();
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        image.setRGB(x, y, buffer.getInt(y * stride + x * 4));
                    }
                }
                return image;
            }
            default -> throw new InvalidInputException("unsupported pixel format " + frame.format());
        }
    }
}
