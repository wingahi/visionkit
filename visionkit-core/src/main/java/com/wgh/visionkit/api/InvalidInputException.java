package com.wgh.visionkit.api;

import java.util.Map;

public final class InvalidInputException extends VisionException {
    public InvalidInputException(String message) {
        super(ErrorCode.INVALID_INPUT, message);
    }

    public InvalidInputException(String message, Throwable cause) {
        super(ErrorCode.INVALID_INPUT, message, cause);
    }

    public InvalidInputException(String message, Map<String, Object> context) {
        super(ErrorCode.INVALID_INPUT, message, context, false, null);
    }
}
