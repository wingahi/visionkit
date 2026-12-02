package com.wgh.visionkit.spi;

import com.wgh.visionkit.segmentation.ForegroundSegmenter;
import com.wgh.visionkit.segmentation.Mog2Config;

/** Optional backend that can build a foreground segmenter. */
public interface ForegroundBackend extends VisionBackend {
    ForegroundSegmenter newSegmenter(Mog2Config config);
}
