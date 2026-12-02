package com.wgh.visionkit.api;

public enum PixelFormat {
    GRAY8(1),
    RGB24(3),
    BGR24(3),
    ARGB32(4);

    private final int bytesPerPixel;

    PixelFormat(int bytesPerPixel) {
        this.bytesPerPixel = bytesPerPixel;
    }

    public int bytesPerPixel() {
        return bytesPerPixel;
    }
}
