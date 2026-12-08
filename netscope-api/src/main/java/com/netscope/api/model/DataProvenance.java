package com.netscope.api.model;

/**
 * Distinguishes whether analytics metrics come from actual simulation runs or placeholder mocks.
 */
public enum DataProvenance {
    LIVE_SIMULATION("Live Simulation Telemetry"),
    MOCK_DATA("Mock Placeholder Baseline"),
    HYBRID("Live Topology + Mock Telemetry");

    private final String label;

    DataProvenance(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
