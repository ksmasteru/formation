package com.docuMind.backend.exception;

// 409: the request conflicts with what exists, e.g. an e-mail already used by another account
public class ConflictException extends RuntimeException {
    public ConflictException(String message) {
        super(message);
    }
}
