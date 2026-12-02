package com.wgh.visionkit.api;

public record Detection(float x1, float y1, float x2, float y2, float score, int classId) {
    public Detection {
        if (Float.isNaN(x1) || Float.isNaN(y1) || Float.isNaN(x2) || Float.isNaN(y2)
                || Float.isNaN(score)) {
            throw new InvalidInputException("detection contains NaN");
        }
        if (x2 < x1 || y2 < y1) {
            throw new InvalidInputException("detection must satisfy x1<=x2 and y1<=y2");
        }
        if (score < 0f || score > 1f) {
            throw new InvalidInputException("score must be in [0,1]");
        }
    }

    public Rect rect() {
        return new Rect(x1, y1, x2, y2);
    }

    public float iou(Detection other) {
        return rect().iou(other.rect());
    }
}
