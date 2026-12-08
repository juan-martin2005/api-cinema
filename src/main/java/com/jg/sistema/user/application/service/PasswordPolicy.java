package com.jg.sistema.user.application.service;

import com.jg.sistema.user.domain.exception.PasswordArgumentException;

import java.nio.charset.StandardCharsets;

/**
 * Shared password strength and encoding-limit validation.
 */
public final class PasswordPolicy {

    private PasswordPolicy() {
    }

    public static void validate(String password) {
        if (password == null || password.isBlank() || password.length() < 8 || password.length() > 72
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new PasswordArgumentException(
                    "Password must be between 8 and 72 characters and maximum 72 bytes in UTF-8"
            );
        }
    }
}
