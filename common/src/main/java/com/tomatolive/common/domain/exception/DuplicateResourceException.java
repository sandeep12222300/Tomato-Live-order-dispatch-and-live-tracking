package com.tomatolive.common.domain.exception;

/**
 * Thrown when attempting to create a resource that violates a uniqueness rule.
 */
public class DuplicateResourceException extends RuntimeException {

    public DuplicateResourceException(String message) {
        super(message);
    }
}
