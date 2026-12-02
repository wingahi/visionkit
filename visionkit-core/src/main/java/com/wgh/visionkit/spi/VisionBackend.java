package com.wgh.visionkit.spi;

import com.wgh.visionkit.api.BackendInfo;

/**
 * Service-provider entry point for optional backends. Implementations are
 * discovered with {@link java.util.ServiceLoader} from
 * {@code META-INF/services/com.wgh.visionkit.spi.VisionBackend}.
 *
 * <p>Providers must not throw from {@link #name()} or {@link #info()}.
 * {@link #isAvailable()} may fail; the registry catches {@link Throwable}
 * (including {@code NoClassDefFoundError} and {@code UnsatisfiedLinkError})
 * and records the failure instead of letting class-loading errors escape.</p>
 */
public interface VisionBackend {
    /** Stable backend name, e.g. {@code "opencv"}, {@code "ejml"}, {@code "pdfbox"}. */
    String name();

    /** Whether the backend can actually be used in this JVM. */
    boolean isAvailable();

    /** Backend metadata, including whether it relies on native code. */
    BackendInfo info();
}
