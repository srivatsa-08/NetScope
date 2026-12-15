package com.netscope.api.exception;

/**
 * Thrown when topology operations fail (missing nodes, duplicate links, disconnected graph constraints).
 */
public class TopologyException extends NetScopeException {
    public TopologyException(String message) {
        super(message);
    }
}
