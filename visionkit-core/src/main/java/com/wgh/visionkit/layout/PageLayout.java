package com.wgh.visionkit.layout;

import com.wgh.visionkit.api.LayoutWarning;

import java.util.List;

public record PageLayout(int pageNo, List<Region> regions,
                         List<Integer> readingOrder, List<Table> tables) {
    public PageLayout {
        regions = List.copyOf(regions);
        readingOrder = List.copyOf(readingOrder);
        tables = List.copyOf(tables);
    }
}
