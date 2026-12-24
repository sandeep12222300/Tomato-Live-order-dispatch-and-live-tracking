package com.tomatolive.auth.application.port;

import com.tomatolive.common.domain.exception.UnauthorizedException;

/**
 * Thrown when a JWT fails verification, distinguishing expiry from other failures.
 */
public class TokenVerificationException extends UnauthorizedException {

    private final boolean expired;

    public TokenVerificationException(String message, boolean expired) {
        super(message);
        this.expired = expired;
    }

    public boolean isExpired() {
        return expired;
    }
}
