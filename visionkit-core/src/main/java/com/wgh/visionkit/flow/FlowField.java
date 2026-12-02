package com.wgh.visionkit.flow;

import com.wgh.visionkit.api.InvalidInputException;

/**
 * Dense flow container. For a sparse query, displacement is stored at the
 * queried pixels and remains zero elsewhere.
 */
public record FlowField(int width, int height, float[] dx, float[] dy) {
    public FlowField {
        if (width <= 0 || height <= 0) {
            throw new InvalidInputException("flow field size must be positive");
        }
        if (dx == null || dy == null || dx.length != width * height || dy.length != width * height) {
            throw new InvalidInputException("flow arrays must have width*height elements");
        }
        dx = dx.clone();
        dy = dy.clone();
    }

    @Override
    public float[] dx() {
        return dx.clone();
    }

    @Override
    public float[] dy() {
        return dy.clone();
    }

    public float dxAt(int x, int y) {
        if (x < 0 || y < 0 || x >= width || y >= height) {
            throw new InvalidInputException("flow coordinate out of bounds");
        }
        return dx[y * width + x];
    }

    public float dyAt(int x, int y) {
        if (x < 0 || y < 0 || x >= width || y >= height) {
            throw new InvalidInputException("flow coordinate out of bounds");
        }
        return dy[y * width + x];
    }
}
