package com.tomatolive.common.domain.exception;

/**
 * Thrown when authentication fails due to invalid credentials or an invalid/expired token.
 */
public class UnauthorizedException extends RuntimeException {

    public UnauthorizedException(String message) {
        super(message);
    }
}
