package com.bridgelabz.payledger.exception;

/**
 * Thrown when attempting to register a user whose username or email already exists.
 */
public class DuplicateUserException extends RuntimeException {

    public DuplicateUserException(String message) {
        super(message);
    }
}
