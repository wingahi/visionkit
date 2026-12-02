package com.wgh.visionkit.layout;

import com.wgh.visionkit.api.Rect;

public record Region(int regionId, Rect bbox, RegionType type, float confidence) {
}
