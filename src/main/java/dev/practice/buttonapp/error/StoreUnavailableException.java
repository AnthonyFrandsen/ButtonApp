package dev.practice.buttonapp.error;

/** Raised when the Redis store cannot be reached. Callers decide whether to degrade or return 503. */
public class StoreUnavailableException extends RuntimeException {
    public StoreUnavailableException(Throwable cause) {
        super("Redis store unavailable", cause);
    }
}
