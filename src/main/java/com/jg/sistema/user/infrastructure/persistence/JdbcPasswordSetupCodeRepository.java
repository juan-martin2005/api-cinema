package com.jg.sistema.user.infrastructure.persistence;

import com.jg.sistema.user.application.port.out.PasswordSetupCodeRepositoryPort;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * JDBC persistence adapter for {@code password_setup_codes}.
 */
@Repository
@RequiredArgsConstructor
public class JdbcPasswordSetupCodeRepository implements PasswordSetupCodeRepositoryPort {

    private final JdbcTemplate jdbc;

    @Override
    public void upsert(UUID userId, String codeHash, LocalDateTime expiresAt, LocalDateTime sentAt) {
        int updated = jdbc.update(
                "UPDATE password_setup_codes SET code_hash = ?, expires_at = ?, attempts = 0, sent_at = ? WHERE user_id = ?",
                codeHash, expiresAt, sentAt, userId
        );
        if (updated == 0) {
            jdbc.update(
                    "INSERT INTO password_setup_codes(user_id, code_hash, expires_at, attempts, sent_at) VALUES (?, ?, ?, 0, ?)",
                    userId, codeHash, expiresAt, sentAt
            );
        }
    }

    @Override
    public Optional<SetupCode> findByUserIdForUpdate(UUID userId) {
        var rows = jdbc.query(
                "SELECT user_id, code_hash, expires_at, attempts, sent_at FROM password_setup_codes WHERE user_id = ? FOR UPDATE",
                (rs, rowNum) -> {
                    Timestamp expiresTs = rs.getTimestamp("expires_at");
                    Timestamp sentTs = rs.getTimestamp("sent_at");
                    return new SetupCode(
                            rs.getObject("user_id", UUID.class),
                            rs.getString("code_hash"),
                            expiresTs != null ? expiresTs.toLocalDateTime() : null,
                            rs.getInt("attempts"),
                            sentTs != null ? sentTs.toLocalDateTime() : null
                    );
                },
                userId
        );
        return rows.stream().findFirst();
    }

    @Override
    public void updateAttempts(UUID userId, int attempts) {
        jdbc.update("UPDATE password_setup_codes SET attempts = ? WHERE user_id = ?", attempts, userId);
    }

    @Override
    public void deleteByUserId(UUID userId) {
        jdbc.update("DELETE FROM password_setup_codes WHERE user_id = ?", userId);
    }
}
