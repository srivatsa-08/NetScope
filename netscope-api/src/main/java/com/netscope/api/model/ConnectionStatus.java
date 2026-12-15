package com.netscope.api.model;

/**
 * Operational state of a link connecting two network devices.
 */
public enum ConnectionStatus {
    ACTIVE("Active"),
    DOWN("Down"),
    DEGRADED("Degraded");

    private final String label;

    ConnectionStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
