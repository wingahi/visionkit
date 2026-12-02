package com.wgh.visionkit.segmentation;

import com.wgh.visionkit.api.BackendInfo;
import com.wgh.visionkit.api.Mask;

import java.util.List;

public record SegmentationResult(Mask foreground, List<Blob> blobs,
                                 float sceneChangeScore, BackendInfo backend) {
}
