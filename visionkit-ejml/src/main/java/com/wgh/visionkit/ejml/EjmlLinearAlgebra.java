package com.wgh.visionkit.ejml;

import com.wgh.visionkit.anomaly.LinearAlgebra;
import com.wgh.visionkit.api.BackendInfo;
import com.wgh.visionkit.math.Svd;

/** EJML-backed linear algebra. */
public final class EjmlLinearAlgebra implements LinearAlgebra {
    private final Svd svd = new EjmlSvd();
    private final String version;

    EjmlLinearAlgebra(String version) {
        this.version = version;
    }

    @Override
    public String name() {
        return "ejml";
    }

    @Override
    public Svd svd() {
        return svd;
    }

    @Override
    public BackendInfo info() {
        return new BackendInfo("ejml", version, false);
    }
}
