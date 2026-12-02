package com.wgh.visionkit.anomaly;

import com.wgh.visionkit.api.BackendInfo;

/**
 * Pluggable linear-algebra provider. The default implementation is the pure
 * Java Jacobi SVD; {@code visionkit-ejml} registers an accelerated provider
 * through the SPI.
 */
public interface LinearAlgebra {
    /** Short backend name, e.g. {@code "pure-java"} or {@code "ejml"}. */
    String name();

    /** SVD implementation bound to this backend. */
    com.wgh.visionkit.math.Svd svd();

    /** Backend metadata recorded in results. */
    BackendInfo info();
}
