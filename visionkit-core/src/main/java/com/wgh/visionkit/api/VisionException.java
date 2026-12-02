package com.wgh.visionkit.api;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public class VisionException extends RuntimeException {
    private final ErrorCode code;
    private final Map<String, Object> context;
    private final boolean retryable;

    public VisionException(ErrorCode code, String message) {
        this(code, message, Map.of(), false, null);
    }

    public VisionException(ErrorCode code, String message, Throwable cause) {
        this(code, message, Map.of(), false, cause);
    }

    public VisionException(ErrorCode code, String message, Map<String, Object> context,
                           boolean retryable, Throwable cause) {
        super(message, cause);
        this.code = code == null ? ErrorCode.INTERNAL : code;
        this.context = Collections.unmodifiableMap(new LinkedHashMap<>(context));
        this.retryable = retryable;
    }

    public ErrorCode code() {
        return code;
    }

    public Map<String, Object> context() {
        return context;
    }

    public boolean retryable() {
        return retryable;
    }
}
