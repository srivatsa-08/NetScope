package com.netscope.api.model;

/**
 * Execution lifecycle states for the discrete-event packet simulation engine.
 */
public enum SimulationState {
    IDLE("Idle"),
    RUNNING("Running"),
    PAUSED("Paused"),
    COMPLETED("Completed");

    private final String label;

    SimulationState(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
