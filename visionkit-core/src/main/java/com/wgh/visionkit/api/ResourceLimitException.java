package com.wgh.visionkit.api;

public final class ResourceLimitException extends VisionException {
    public ResourceLimitException(String message) {
        super(ErrorCode.RESOURCE_LIMIT_EXCEEDED, message, java.util.Map.of(), true, null);
    }
}
