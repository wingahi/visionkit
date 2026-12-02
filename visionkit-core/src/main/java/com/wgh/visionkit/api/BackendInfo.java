package com.wgh.visionkit.api;

public record BackendInfo(String name, String version, boolean nativeBackend) {
    public static BackendInfo pureJava() {
        return new BackendInfo("pure-java", "0.1.0", false);
    }
}
