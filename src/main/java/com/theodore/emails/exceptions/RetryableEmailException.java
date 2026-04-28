package com.theodore.emails.exceptions;

/**
 * Thrown for transient failures that should be retried (network issues, rate limits, 5xx).
 * The retry interceptor in the listener container will catch this.
 */
public class RetryableEmailException extends RuntimeException {

    public RetryableEmailException(String message) {
        super(message);
    }

    public RetryableEmailException(String message, Throwable cause) {
        super(message, cause);
    }
}
