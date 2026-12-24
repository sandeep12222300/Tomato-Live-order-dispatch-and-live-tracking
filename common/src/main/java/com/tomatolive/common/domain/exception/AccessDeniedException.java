package com.tomatolive.common.domain.exception;

/**
 * Thrown when an operation is attempted on a resource the caller does not own.
 */
public class AccessDeniedException extends RuntimeException {

    public AccessDeniedException(String message) {
        super(message);
    }
}
