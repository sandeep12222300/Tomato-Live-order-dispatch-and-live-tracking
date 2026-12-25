package com.tomatolive.common.domain.exception;

/**
 * Thrown when a backing infrastructure dependency (e.g. Redis) is temporarily unavailable.
 */
public class ServiceUnavailableException extends RuntimeException {

    public ServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
