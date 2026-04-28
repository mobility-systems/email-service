package com.theodore.emails.exceptions;

/**
 * Thrown for permanent failures that should NOT be retried (invalid address, 400, auth failure).
 * The message goes directly to the DLQ.
 */
public class NonRetryableEmailException extends RuntimeException {

    public NonRetryableEmailException(String message) {
        super(message);
    }

    public NonRetryableEmailException(String message, Throwable cause) {
        super(message, cause);
    }
}
