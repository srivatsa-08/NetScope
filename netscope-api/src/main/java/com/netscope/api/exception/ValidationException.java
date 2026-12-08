package com.netscope.api.exception;

/**
 * Thrown when user input or model state violates NetScope validation rules.
 */
public class ValidationException extends NetScopeException {
    public ValidationException(String message) {
        super(message);
    }
}
