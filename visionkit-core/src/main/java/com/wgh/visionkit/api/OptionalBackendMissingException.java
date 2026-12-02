package com.wgh.visionkit.api;

public final class OptionalBackendMissingException extends VisionException {
    public OptionalBackendMissingException(String message) {
        super(ErrorCode.OPTIONAL_BACKEND_MISSING, message, java.util.Map.of(), true, null);
    }
}
