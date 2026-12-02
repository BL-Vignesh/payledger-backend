package com.bridgelabz.payledger.exception;

/**
 * Thrown when a requested user account does not exist in {@code payledger.app_user}.
 */
public class UserNotFoundException extends RuntimeException {

    public UserNotFoundException(String message) {
        super(message);
    }
}
