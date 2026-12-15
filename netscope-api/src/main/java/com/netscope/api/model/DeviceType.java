package com.netscope.api.model;

/**
 * Supported network hardware categories in NetScope.
 */
public enum DeviceType {
    COMPUTER("Workstation", "PC", 1000, 2.0),
    ROUTER("Router", "RTR", 10000, 1.5),
    SWITCH("Layer-2 Switch", "SW", 10000, 0.5),
    SERVER("Application Server", "SRV", 10000, 1.0);

    private final String displayName;
    private final String shortPrefix;
    private final int defaultBandwidthMbps;
    private final double defaultProcessingDelayMs;

    DeviceType(String displayName, String shortPrefix, int defaultBandwidthMbps, double defaultProcessingDelayMs) {
        this.displayName = displayName;
        this.shortPrefix = shortPrefix;
        this.defaultBandwidthMbps = defaultBandwidthMbps;
        this.defaultProcessingDelayMs = defaultProcessingDelayMs;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getShortPrefix() {
        return shortPrefix;
    }

    public int getDefaultBandwidthMbps() {
        return defaultBandwidthMbps;
    }

    public double getDefaultProcessingDelayMs() {
        return defaultProcessingDelayMs;
    }
}
