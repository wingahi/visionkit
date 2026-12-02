package com.wgh.visionkit.api;

import java.util.Arrays;

public final class Mask {
    private final int width;
    private final int height;
    private final byte[] data;

    public Mask(int width, int height) {
        if (width <= 0 || height <= 0) {
            throw new InvalidInputException("mask size must be positive");
        }
        this.width = width;
        this.height = height;
        this.data = new byte[width * height];
    }

    public Mask(int width, int height, byte[] data) {
        if (width <= 0 || height <= 0 || data == null || data.length != width * height) {
            throw new InvalidInputException("invalid mask data");
        }
        this.width = width;
        this.height = height;
        this.data = Arrays.copyOf(data, data.length);
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public boolean get(int x, int y) {
        if (x < 0 || y < 0 || x >= width || y >= height) {
            return false;
        }
        return data[y * width + x] != 0;
    }

    public void set(int x, int y, boolean value) {
        if (x < 0 || y < 0 || x >= width || y >= height) {
            throw new InvalidInputException("mask coordinate out of bounds");
        }
        data[y * width + x] = (byte) (value ? 1 : 0);
    }

    public int count() {
        int c = 0;
        for (byte b : data) {
            if (b != 0) {
                c++;
            }
        }
        return c;
    }

    public Rect boundingBox() {
        int minX = width;
        int minY = height;
        int maxX = -1;
        int maxY = -1;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (data[y * width + x] != 0) {
                    minX = Math.min(minX, x);
                    minY = Math.min(minY, y);
                    maxX = Math.max(maxX, x);
                    maxY = Math.max(maxY, y);
                }
            }
        }
        if (maxX < 0) {
            return new Rect(0, 0, 0, 0);
        }
        return new Rect(minX, minY, maxX + 1, maxY + 1);
    }

    public byte[] toByteArray() {
        return Arrays.copyOf(data, data.length);
    }

    public Mask copy() {
        return new Mask(width, height, data);
    }
}
