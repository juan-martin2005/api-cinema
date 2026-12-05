package com.jg.sistema.auth.application.port.in;

import com.jg.sistema.auth.application.command.TokenPair;
import com.jg.sistema.auth.domain.model.RefreshToken;

import java.util.UUID;

public interface RefreshTokenUseCase {
    String createRefreshToken(UUID userId);
    RefreshToken verifyExpiration(RefreshToken token);
    TokenPair refreshAccessToken(String refreshToken);
    void deleteRefreshTokenByToken(String refreshToken);
}
