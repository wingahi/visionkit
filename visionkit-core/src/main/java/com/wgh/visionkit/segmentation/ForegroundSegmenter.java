package com.wgh.visionkit.segmentation;

import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.Mask;

public interface ForegroundSegmenter extends AutoCloseable {
    SegmentationResult update(ImageFrame frame);

    void reset();

    @Override
    void close();
}
