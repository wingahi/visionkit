package com.wgh.visionkit.api;

import java.nio.ByteBuffer;

public final class ImageFrame {
    private final int width;
    private final int height;
    private final int strideBytes;
    private final PixelFormat format;
    private final ByteBuffer buffer;
    /** Heap backing array when available; lets hot loops bypass buffer bounds checks. */
    private final byte[] array;
    private final int arrayBase;
    private final long frameId;
    private final long timestampNanos;

    private ImageFrame(int width, int height, int strideBytes, PixelFormat format,
                       ByteBuffer buffer, byte[] array, int arrayBase,
                       long frameId, long timestampNanos) {
        this.width = width;
        this.height = height;
        this.strideBytes = strideBytes;
        this.format = format;
        this.buffer = buffer.asReadOnlyBuffer();
        this.array = array;
        this.arrayBase = arrayBase;
        this.frameId = frameId;
        this.timestampNanos = timestampNanos;
    }

    public static ImageFrame wrap(int width, int height, int strideBytes,
                                  PixelFormat format, ByteBuffer buffer,
                                  long frameId, long timestampNanos) {
        if (width <= 0 || height <= 0) {
            throw new InvalidImageException("width/height must be positive");
        }
        if (format == null) {
            throw new InvalidInputException("format is null");
        }
        int minStride = width * format.bytesPerPixel();
        if (strideBytes < minStride) {
            throw new InvalidImageException("strideBytes < width*bytesPerPixel");
        }
        if (buffer == null || buffer.remaining() < strideBytes * height) {
            throw new InvalidImageException("buffer is too small for image");
        }
        byte[] array = null;
        int arrayBase = 0;
        boolean bigEndian = buffer.order() == java.nio.ByteOrder.BIG_ENDIAN;
        if (buffer.hasArray() && (format != PixelFormat.ARGB32 || bigEndian)) {
            array = buffer.array();
            arrayBase = buffer.arrayOffset();
        }
        return new ImageFrame(width, height, strideBytes, format, buffer, array, arrayBase,
                frameId, timestampNanos);
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public int strideBytes() {
        return strideBytes;
    }

    public PixelFormat format() {
        return format;
    }

    public ByteBuffer buffer() {
        return buffer.asReadOnlyBuffer();
    }

    public long frameId() {
        return frameId;
    }

    public long timestampNanos() {
        return timestampNanos;
    }

    public int grayAt(int x, int y) {
        if (x < 0 || y < 0 || x >= width || y >= height) {
            throw new InvalidImageException("pixel out of bounds");
        }
        int index = y * strideBytes + x * format.bytesPerPixel();
        if (array != null) {
            int base = arrayBase + index;
            return switch (format) {
                case GRAY8 -> array[base] & 0xFF;
                case RGB24, BGR24 -> {
                    int b0 = array[base] & 0xFF;
                    int b1 = array[base + 1] & 0xFF;
                    int b2 = array[base + 2] & 0xFF;
                    int r = format == PixelFormat.RGB24 ? b0 : b2;
                    int g = b1;
                    int b = format == PixelFormat.RGB24 ? b2 : b0;
                    yield (int) Math.round(0.299 * r + 0.587 * g + 0.114 * b);
                }
                case ARGB32 -> {
                    int argb = ((array[base] & 0xFF) << 24) | ((array[base + 1] & 0xFF) << 16)
                            | ((array[base + 2] & 0xFF) << 8) | (array[base + 3] & 0xFF);
                    int r = (argb >> 16) & 0xFF;
                    int g = (argb >> 8) & 0xFF;
                    int b = argb & 0xFF;
                    yield (int) Math.round(0.299 * r + 0.587 * g + 0.114 * b);
                }
            };
        }
        return switch (format) {
            case GRAY8 -> buffer.get(index) & 0xFF;
            case RGB24, BGR24 -> {
                int b0 = buffer.get(index) & 0xFF;
                int b1 = buffer.get(index + 1) & 0xFF;
                int b2 = buffer.get(index + 2) & 0xFF;
                int r = format == PixelFormat.RGB24 ? b0 : b2;
                int g = b1;
                int b = format == PixelFormat.RGB24 ? b2 : b0;
                yield (int) Math.round(0.299 * r + 0.587 * g + 0.114 * b);
            }
            case ARGB32 -> {
                int argb = buffer.getInt(index);
                int r = (argb >> 16) & 0xFF;
                int g = (argb >> 8) & 0xFF;
                int b = argb & 0xFF;
                yield (int) Math.round(0.299 * r + 0.587 * g + 0.114 * b);
            }
        };
    }

    public int rgbAt(int x, int y) {
        if (x < 0 || y < 0 || x >= width || y >= height) {
            throw new InvalidImageException("pixel out of bounds");
        }
        int index = y * strideBytes + x * format.bytesPerPixel();
        if (array != null) {
            int base = arrayBase + index;
            return switch (format) {
                case GRAY8 -> {
                    int v = array[base] & 0xFF;
                    yield (v << 16) | (v << 8) | v;
                }
                case RGB24 -> {
                    int r = array[base] & 0xFF;
                    int g = array[base + 1] & 0xFF;
                    int b = array[base + 2] & 0xFF;
                    yield (r << 16) | (g << 8) | b;
                }
                case BGR24 -> {
                    int b = array[base] & 0xFF;
                    int g = array[base + 1] & 0xFF;
                    int r = array[base + 2] & 0xFF;
                    yield (r << 16) | (g << 8) | b;
                }
                case ARGB32 -> (((array[base + 1] & 0xFF) << 16)
                        | ((array[base + 2] & 0xFF) << 8) | (array[base + 3] & 0xFF));
            };
        }
        return switch (format) {
            case GRAY8 -> {
                int v = buffer.get(index) & 0xFF;
                yield (v << 16) | (v << 8) | v;
            }
            case RGB24 -> {
                int r = buffer.get(index) & 0xFF;
                int g = buffer.get(index + 1) & 0xFF;
                int b = buffer.get(index + 2) & 0xFF;
                yield (r << 16) | (g << 8) | b;
            }
            case BGR24 -> {
                int b = buffer.get(index) & 0xFF;
                int g = buffer.get(index + 1) & 0xFF;
                int r = buffer.get(index + 2) & 0xFF;
                yield (r << 16) | (g << 8) | b;
            }
            case ARGB32 -> buffer.getInt(index) & 0x00FFFFFF;
        };
    }
}
