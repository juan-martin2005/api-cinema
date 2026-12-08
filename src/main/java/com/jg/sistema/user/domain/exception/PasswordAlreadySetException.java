package com.jg.sistema.user.domain.exception;

public class PasswordAlreadySetException extends RuntimeException {
    public PasswordAlreadySetException(String message) {
        super(message);
    }
}
