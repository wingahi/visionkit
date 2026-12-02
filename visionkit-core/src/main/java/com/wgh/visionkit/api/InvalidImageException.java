package com.wgh.visionkit.api;

import java.util.Map;

public final class InvalidImageException extends VisionException {
    public InvalidImageException(String message) {
        super(ErrorCode.INVALID_IMAGE, message);
    }

    public InvalidImageException(String message, Throwable cause) {
        super(ErrorCode.INVALID_IMAGE, message, cause);
    }

    public InvalidImageException(String message, Map<String, Object> context) {
        super(ErrorCode.INVALID_IMAGE, message, context, false, null);
    }
}
