package com.wgh.visionkit.spi;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe registry of optional backends discovered once at class
 * initialisation. Unavailable providers and load failures are retained so
 * callers can audit why a backend was not used.
 */
public final class BackendRegistry {
    private final Map<String, VisionBackend> available = new LinkedHashMap<>();
    private final Map<String, String> initialFailures = new LinkedHashMap<>();
    private final Map<String, String> runtimeFailures = new ConcurrentHashMap<>();

    BackendRegistry() {
        load();
    }

    public List<VisionBackend> available() {
        return Collections.unmodifiableList(new ArrayList<>(available.values()));
    }

    public Optional<VisionBackend> find(String name) {
        return Optional.ofNullable(available.get(name));
    }

    /** Failures from discovery plus failures recorded at runtime. */
    public Map<String, String> failures() {
        Map<String, String> merged = new LinkedHashMap<>(initialFailures);
        merged.putAll(runtimeFailures);
        return Collections.unmodifiableMap(merged);
    }

    /**
     * Records a runtime backend failure. Called when a provider is present but
     * cannot create or operate its implementation.
     */
    public void recordFailure(String name, Throwable error) {
        if (name != null) {
            runtimeFailures.put(name, describe(error));
        }
    }

    private void load() {
        ServiceLoader<VisionBackend> loader;
        try {
            loader = ServiceLoader.load(VisionBackend.class, VisionBackend.class.getClassLoader());
        } catch (Throwable t) {
            initialFailures.put("service-loader", describe(t));
            return;
        }
        Iterator<VisionBackend> iterator;
        try {
            iterator = loader.iterator();
        } catch (Throwable t) {
            initialFailures.put("service-loader", describe(t));
            return;
        }
        int index = 0;
        while (true) {
            VisionBackend backend;
            try {
                if (!iterator.hasNext()) {
                    break;
                }
                backend = iterator.next();
            } catch (ServiceConfigurationError | LinkageError t) {
                initialFailures.put("provider-" + index++, describe(t));
                continue;
            } catch (Throwable t) {
                initialFailures.put("provider-" + index++, describe(t));
                continue;
            }
            String name;
            try {
                name = backend.name();
            } catch (Throwable t) {
                initialFailures.put("provider-" + index++, describe(t));
                continue;
            }
            try {
                if (backend.isAvailable()) {
                    available.put(name, backend);
                } else {
                    initialFailures.put(name, "isAvailable() returned false");
                }
            } catch (Throwable t) {
                initialFailures.put(name, describe(t));
            }
        }
    }

    private static String describe(Throwable error) {
        if (error == null) {
            return "unknown";
        }
        String message = error.getMessage();
        return error.getClass().getName() + (message == null ? "" : ": " + message);
    }
}
