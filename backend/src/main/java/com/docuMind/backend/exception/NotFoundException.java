package com.docuMind.backend.exception;

// 404: the thing does not exist, or belongs to another formation, or a student may not see it yet
public class NotFoundException extends RuntimeException {
    public NotFoundException(String message) {
        super(message);
    }
}
