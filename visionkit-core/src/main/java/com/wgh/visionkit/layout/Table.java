package com.wgh.visionkit.layout;

import com.wgh.visionkit.api.Rect;

public record Table(Rect bbox, int rows, int cols, java.util.List<TableCell> cells) {
    public Table {
        cells = cells == null ? java.util.List.of() : java.util.List.copyOf(cells);
    }
}
