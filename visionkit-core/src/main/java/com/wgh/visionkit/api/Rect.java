package com.wgh.visionkit.api;

public record Rect(float x1, float y1, float x2, float y2) {
    public Rect {
        if (Float.isNaN(x1) || Float.isNaN(y1) || Float.isNaN(x2) || Float.isNaN(y2)) {
            throw new InvalidInputException("Rect contains NaN");
        }
        if (x2 < x1 || y2 < y1) {
            throw new InvalidInputException("Rect must satisfy x1<=x2 and y1<=y2");
        }
    }

    public float width() {
        return x2 - x1;
    }

    public float height() {
        return y2 - y1;
    }

    public float area() {
        return width() * height();
    }

    public Point2D center() {
        return new Point2D((x1 + x2) * 0.5f, (y1 + y2) * 0.5f);
    }

    public Rect intersection(Rect other) {
        float nx1 = Math.max(x1, other.x1);
        float ny1 = Math.max(y1, other.y1);
        float nx2 = Math.min(x2, other.x2);
        float ny2 = Math.min(y2, other.y2);
        if (nx2 <= nx1 || ny2 <= ny1) {
            return new Rect(nx1, ny1, nx1, ny1);
        }
        return new Rect(nx1, ny1, nx2, ny2);
    }

    public float iou(Rect other) {
        float inter = intersection(other).area();
        float union = area() + other.area() - inter;
        return union <= 0f ? 0f : inter / union;
    }

    public Rect expand(float dx, float dy) {
        return new Rect(x1 - dx, y1 - dy, x2 + dx, y2 + dy);
    }

    public boolean contains(float x, float y) {
        return x >= x1 && x < x2 && y >= y1 && y < y2;
    }
}
