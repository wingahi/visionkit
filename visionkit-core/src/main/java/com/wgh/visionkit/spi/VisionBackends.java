package com.wgh.visionkit.spi;

import com.wgh.visionkit.anomaly.LinearAlgebra;
import com.wgh.visionkit.anomaly.PureJavaLinearAlgebra;
import com.wgh.visionkit.api.BackendPolicy;
import com.wgh.visionkit.api.ErrorCode;
import com.wgh.visionkit.api.InvalidInputException;
import com.wgh.visionkit.api.LinearAlgebraBackend;
import com.wgh.visionkit.api.OptionalBackendMissingException;
import com.wgh.visionkit.api.VisionException;
import com.wgh.visionkit.segmentation.ForegroundSegmenter;
import com.wgh.visionkit.segmentation.Mog2Config;
import com.wgh.visionkit.segmentation.Mog2ForegroundSegmenter;

import java.util.Map;

/**
 * Entry point for optional backends.
 *
 * <p>The default policy is pure Java; optional modules are only used when the
 * caller asks for them. A missing backend either falls back to pure Java
 * ({@link BackendPolicy#PREFER_NATIVE}) or raises
 * {@link OptionalBackendMissingException} ({@link BackendPolicy#REQUIRE_NATIVE}).</p>
 */
public final class VisionBackends {
    private VisionBackends() {
    }

    private static final class Holder {
        private static final BackendRegistry REGISTRY = new BackendRegistry();
    }

    public static BackendRegistry registry() {
        return Holder.REGISTRY;
    }

    /**
     * Creates a foreground segmenter according to policy.
     *
     * <p>With {@code PREFER_NATIVE}, a provider failure falls back to the pure
     * Java implementation and is recorded in the registry. With
     * {@code REQUIRE_NATIVE}, a provider failure raises
     * {@code OPTIONAL_BACKEND_FAILED}. Runtime failures inside an already
     * created native segmenter are never silently swapped for pure Java: they
     * surface as {@code OPTIONAL_BACKEND_FAILED} so the caller controls the
     * quality trade-off.</p>
     */
    public static ForegroundSegmenter newForegroundSegmenter(BackendPolicy policy, Mog2Config config) {
        if (policy == null) {
            throw new InvalidInputException("policy is null");
        }
        if (config == null) {
            throw new InvalidInputException("config is null");
        }
        if (policy == BackendPolicy.PURE_JAVA) {
            return new Mog2ForegroundSegmenter(config);
        }
        ForegroundBackend backend = firstForegroundBackend();
        if (backend == null) {
            if (policy == BackendPolicy.REQUIRE_NATIVE) {
                throw new OptionalBackendMissingException(
                        "no optional foreground backend is available; available="
                                + availableNames());
            }
            return new Mog2ForegroundSegmenter(config);
        }
        try {
            return backend.newSegmenter(config);
        } catch (Throwable t) {
            registry().recordFailure(backend.name(), t);
            if (policy == BackendPolicy.REQUIRE_NATIVE) {
                throw backendFailure(backend.name(), t);
            }
            return new Mog2ForegroundSegmenter(config);
        }
    }

    /**
     * Creates a linear-algebra backend according to policy. The pure Java
     * implementation is always available, so {@code PREFER_NATIVE} silently
     * uses it when no accelerated provider exists.
     */
    public static LinearAlgebra newLinearAlgebra(BackendPolicy policy) {
        if (policy == null) {
            throw new InvalidInputException("policy is null");
        }
        if (policy == BackendPolicy.PURE_JAVA) {
            return PureJavaLinearAlgebra.INSTANCE;
        }
        LinearAlgebraProvider provider = firstLinearAlgebraProvider();
        if (provider == null) {
            if (policy == BackendPolicy.REQUIRE_NATIVE) {
                throw new OptionalBackendMissingException(
                        "no optional linear-algebra backend is available; available="
                                + availableNames());
            }
            return PureJavaLinearAlgebra.INSTANCE;
        }
        try {
            return provider.linearAlgebra();
        } catch (Throwable t) {
            registry().recordFailure(provider.name(), t);
            if (policy == BackendPolicy.REQUIRE_NATIVE) {
                throw backendFailure(provider.name(), t);
            }
            return PureJavaLinearAlgebra.INSTANCE;
        }
    }

    /**
     * Resolves the explicit backend requested by {@code RpcaConfig}. Asking for
     * EJML is an explicit opt-in, therefore a missing provider is reported
     * rather than silently replaced.
     */
    public static LinearAlgebra resolveLinearAlgebra(LinearAlgebraBackend backend) {
        if (backend == null) {
            throw new InvalidInputException("linearAlgebra is null");
        }
        return switch (backend) {
            case PURE_JAVA -> PureJavaLinearAlgebra.INSTANCE;
            case EJML -> {
                VisionBackend found = registry().find("ejml").orElse(null);
                if (!(found instanceof LinearAlgebraProvider provider)) {
                    throw new OptionalBackendMissingException(
                            "EJML backend is not available; available=" + availableNames());
                }
                try {
                    yield provider.linearAlgebra();
                } catch (Throwable t) {
                    registry().recordFailure("ejml", t);
                    throw backendFailure("ejml", t);
                }
            }
        };
    }

    private static ForegroundBackend firstForegroundBackend() {
        for (VisionBackend backend : registry().available()) {
            if (backend instanceof ForegroundBackend foregroundBackend) {
                return foregroundBackend;
            }
        }
        return null;
    }

    private static LinearAlgebraProvider firstLinearAlgebraProvider() {
        for (VisionBackend backend : registry().available()) {
            if (backend instanceof LinearAlgebraProvider provider) {
                return provider;
            }
        }
        return null;
    }

    private static String availableNames() {
        StringBuilder builder = new StringBuilder();
        for (VisionBackend backend : registry().available()) {
            if (builder.length() > 0) {
                builder.append(',');
            }
            builder.append(backend.name());
        }
        return builder.length() == 0 ? "<none>" : builder.toString();
    }

    private static VisionException backendFailure(String name, Throwable cause) {
        return new VisionException(ErrorCode.OPTIONAL_BACKEND_FAILED,
                "optional backend '" + name + "' failed: " + cause,
                Map.of("backend", name), true, cause);
    }
}
