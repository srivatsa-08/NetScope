package com.netscope.api.model;

/**
 * Operational state of a simulated network device.
 */
public enum DeviceStatus {
    ONLINE("Online"),
    OFFLINE("Offline"),
    CONGESTED("Congested"),
    MAINTENANCE("Maintenance");

    private final String label;

    DeviceStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
