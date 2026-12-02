package com.wgh.visionkit.layout;

import com.wgh.visionkit.api.Rect;

public record TableCell(int row, int col, int rowSpan, int colSpan,
                        String text, Rect bbox) {
}
