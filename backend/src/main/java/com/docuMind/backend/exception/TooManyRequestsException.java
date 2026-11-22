package com.docuMind.backend.exception;

// 429: a rate limit (RateLimiter) was passed
public class TooManyRequestsException extends RuntimeException {
    public TooManyRequestsException(String message) {
        super(message);
    }
}
