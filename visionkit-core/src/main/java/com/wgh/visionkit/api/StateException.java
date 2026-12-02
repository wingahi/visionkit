package com.wgh.visionkit.api;

public final class StateException extends VisionException {
    public StateException(ErrorCode code, String message) {
        super(code, message);
    }
}
