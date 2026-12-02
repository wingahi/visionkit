package com.wgh.visionkit.spi;

import com.wgh.visionkit.anomaly.LinearAlgebra;

/** Optional backend that can provide an accelerated linear-algebra implementation. */
public interface LinearAlgebraProvider extends VisionBackend {
    LinearAlgebra linearAlgebra();
}
