package com.jg.sistema.user.application.port.out;

import com.jg.sistema.user.domain.model.User;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserRepositoryPort {
    long sessionVersion(String email);
    void revokeSessions(UUID userId);
    List<User> findAll();
    Optional<User> findById(UUID id);
    Optional<User> findByIdForUpdate(UUID id);
    Optional<User> findByEmail(String email);
    Optional<User> findByEmailWithRoles(String email);
    void save(User user);
    void updateStatus(UUID id, boolean isActive, LocalDateTime updatedAt);
    void updatePassword(UUID id, String password, LocalDateTime updatedAt);
}
