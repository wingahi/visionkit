package com.wgh.visionkit.layout;

import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.api.LineSegment;
import com.wgh.visionkit.api.PageSize;
import com.wgh.visionkit.api.Rect;

import java.util.List;

public record LayoutInput(PageSize pageSize, List<TextBlock> textBlocks,
                          List<LineSegment> rules, List<Rect> imageBlocks) {
    public LayoutInput {
        if (pageSize == null) {
            throw new InvalidInputException("pageSize is null");
        }
        if (textBlocks != null) {
            for (TextBlock block : textBlocks) {
                if (block == null) {
                    throw new InvalidInputException("text block is null");
                }
            }
        }
        if (rules != null) {
            for (LineSegment rule : rules) {
                if (rule == null) {
                    throw new InvalidInputException("rule is null");
                }
            }
        }
        if (imageBlocks != null) {
            for (Rect image : imageBlocks) {
                if (image == null) {
                    throw new InvalidInputException("image block is null");
                }
            }
        }
        textBlocks = textBlocks == null ? List.of() : List.copyOf(textBlocks);
        rules = rules == null ? List.of() : List.copyOf(rules);
        imageBlocks = imageBlocks == null ? List.of() : List.copyOf(imageBlocks);
    }
}
