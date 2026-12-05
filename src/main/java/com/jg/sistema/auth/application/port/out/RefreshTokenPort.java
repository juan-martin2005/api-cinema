package com.jg.sistema.auth.application.port.out;

import com.jg.sistema.auth.domain.model.RefreshToken;

import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenPort {
    Optional<RefreshToken> findByToken(String token);
    void save(RefreshToken refreshToken);
    void deleteByUserId(UUID userId);
    void deleteByToken(String token);
    void deleteById(Long id);
}
