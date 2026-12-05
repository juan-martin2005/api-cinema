package com.jg.sistema.auth.infrastructure.persistence.repository;

import com.jg.sistema.auth.infrastructure.persistence.entities.EmailVerificationEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Optional;

public interface PostgreSqlEmailVerificationRepository extends JpaRepository<EmailVerificationEntity, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<EmailVerificationEntity> findByEmail(String email);

    void deleteByEmail(String email);
}
