package com.jg.sistema.user.application.port.out;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

public interface PasswordSetupCodeRepositoryPort {

    record SetupCode(
            UUID userId,
            String codeHash,
            LocalDateTime expiresAt,
            int attempts,
            LocalDateTime sentAt
    ) {
    }

    void upsert(UUID userId, String codeHash, LocalDateTime expiresAt, LocalDateTime sentAt);

    Optional<SetupCode> findByUserIdForUpdate(UUID userId);

    void updateAttempts(UUID userId, int attempts);

    void deleteByUserId(UUID userId);
}
