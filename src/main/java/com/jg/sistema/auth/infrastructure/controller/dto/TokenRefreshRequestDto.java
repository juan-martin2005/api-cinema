package com.jg.sistema.auth.infrastructure.controller.dto;

import jakarta.validation.constraints.NotBlank;

public record TokenRefreshRequestDto(
        @NotBlank String refreshToken
) {
}
