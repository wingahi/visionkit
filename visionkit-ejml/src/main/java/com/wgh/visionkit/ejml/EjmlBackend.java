package com.wgh.visionkit.ejml;

import com.wgh.visionkit.anomaly.LinearAlgebra;
import com.wgh.visionkit.api.BackendInfo;
import com.wgh.visionkit.spi.LinearAlgebraProvider;

/**
 * Optional EJML backend. EJML is a pure-Java library, so
 * {@link BackendInfo#nativeBackend()} is {@code false}; it is still an optional
 * accelerated backend for the {@code BackendPolicy} machinery.
 */
public final class EjmlBackend implements LinearAlgebraProvider {

    @Override
    public String name() {
        return "ejml";
    }

    @Override
    public boolean isAvailable() {
        try {
            Class<?> simple = Class.forName("org.ejml.simple.SimpleMatrix");
            simple.getMethod("svd", boolean.class);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    public BackendInfo info() {
        return new BackendInfo("ejml", version(), false);
    }

    @Override
    public LinearAlgebra linearAlgebra() {
        return new EjmlLinearAlgebra(version());
    }

    static String version() {
        try {
            Class<?> simple = Class.forName("org.ejml.simple.SimpleMatrix");
            Package pkg = simple.getPackage();
            String version = pkg == null ? null : pkg.getImplementationVersion();
            return version == null ? "unknown" : version;
        } catch (Throwable t) {
            return "unknown";
        }
    }
}
