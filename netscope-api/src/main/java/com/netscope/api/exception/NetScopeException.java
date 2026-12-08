package com.netscope.api.exception;

/**
 * Base runtime exception for all NetScope domain and service errors.
 */
public class NetScopeException extends RuntimeException {
    public NetScopeException(String message) {
        super(message);
    }

    public NetScopeException(String message, Throwable cause) {
        super(message, cause);
    }
}
