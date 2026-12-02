package com.wgh.visionkit.layout;

import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.api.Rect;

public record TextBlock(String text, Rect bbox, float fontSize, float confidence) {
    public TextBlock {
        if (bbox == null) {
            throw new InvalidInputException("text block bbox is null");
        }
        if (text == null) {
            text = "";
        }
        if (fontSize < 0f || confidence < 0f || confidence > 1f) {
            throw new InvalidInputException("fontSize/confidence out of range");
        }
    }
}
