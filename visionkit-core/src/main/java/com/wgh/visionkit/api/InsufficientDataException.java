package com.wgh.visionkit.api;

public final class InsufficientDataException extends VisionException {
    public InsufficientDataException(String message) {
        super(ErrorCode.INSUFFICIENT_DATA, message, java.util.Map.of(), true, null);
    }
}
