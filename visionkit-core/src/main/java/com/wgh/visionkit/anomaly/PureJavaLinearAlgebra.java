package com.wgh.visionkit.anomaly;

import com.wgh.visionkit.api.BackendInfo;
import com.wgh.visionkit.math.PureJavaSvd;
import com.wgh.visionkit.math.Svd;

/** Default JDK-only linear algebra backend. Stateless and thread-safe. */
public final class PureJavaLinearAlgebra implements LinearAlgebra {
    public static final PureJavaLinearAlgebra INSTANCE = new PureJavaLinearAlgebra();

    private final Svd svd = new PureJavaSvd();

    private PureJavaLinearAlgebra() {
    }

    @Override
    public String name() {
        return "pure-java";
    }

    @Override
    public Svd svd() {
        return svd;
    }

    @Override
    public BackendInfo info() {
        return BackendInfo.pureJava();
    }
}
