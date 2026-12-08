package com.netscope.api.exception;

/**
 * Thrown when simulation lifecycle operations encounter an invalid state or execution failure.
 */
public class SimulationException extends NetScopeException {
    public SimulationException(String message) {
        super(message);
    }

    public SimulationException(String message, Throwable cause) {
        super(message, cause);
    }
}
