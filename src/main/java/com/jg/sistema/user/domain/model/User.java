package com.jg.sistema.user.domain.model;

import java.time.LocalDateTime;
import java.util.Set;
import java.util.UUID;

public record User(
        UUID id,
        String name,
        String lastName,
        String email,
        String password,
        Boolean isActive,
        Set<Role> roles,
        Boolean isVerified,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    private User copy(String password, Boolean isActive, LocalDateTime updatedAtAt) {
        return new User(
                id,
                name,
                lastName,
                email,
                password,
                isActive,
                roles,
                isVerified,
                createdAt,
                updatedAtAt
        );
    }

    public User create(UUID id, String name, String lastName, String email, String password, Set<Role> roles) {
        return create(id, name, lastName, email, password, roles, LocalDateTime.now());
    }

    public User create(UUID id, String name, String lastName, String email, String password, Set<Role> roles, LocalDateTime now) {
        return new User(
                id,
                name,
                lastName,
                email,
                password,
                true,
                roles,
                true,
                now,
                now
        );
    }

    public User register(UUID id, String name, String lastName, String email, String password, Set<Role> roles) {
        return register(id, name, lastName, email, password, roles, LocalDateTime.now());
    }

    public User register(UUID id, String name, String lastName, String email, String password, Set<Role> roles, LocalDateTime now) {
        return new User(
                id,
                name,
                lastName,
                email,
                password,
                false,
                roles,
                false,
                now,
                now
        );
    }

    public User changePassword(String newPassword) {
        return changePassword(newPassword, LocalDateTime.now());
    }

    public User changePassword(String newPassword, LocalDateTime now) {
        return copy(newPassword, isActive, now);
    }

    public User activate() {
        return activate(LocalDateTime.now());
    }

    public User activate(LocalDateTime now) {
        if (Boolean.TRUE.equals(isActive)) return this;
        return copy(password, true, now);
    }

    public User deactivate() {
        return deactivate(LocalDateTime.now());
    }

    public User deactivate(LocalDateTime now) {
        if (!Boolean.TRUE.equals(isActive)) return this;
        return copy(password, false, now);
    }
}
