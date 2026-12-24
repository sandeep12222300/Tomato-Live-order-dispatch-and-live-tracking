package com.tomatolive.common.domain.exception;

/**
 * Thrown when a domain invariant or business rule is violated.
 */
public class DomainRuleViolationException extends RuntimeException {

    public DomainRuleViolationException(String message) {
        super(message);
    }
}
