package com.wgh.visionkit.layout;

import com.wgh.visionkit.api.LayoutWarning;

import java.util.List;

public record LayoutResult(List<PageLayout> pages, List<LayoutWarning> warnings) {
    public LayoutResult {
        pages = List.copyOf(pages);
        warnings = List.copyOf(warnings);
    }
}
