package com.jg.sistema.cinema.infrastructure.controller.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.util.Set;

public record CinemaRequestDto(
        @NotBlank(message = "Cinema name is required")
        @Size(max = 255)
        String name,

        @Size(max = 255)
        String img,

        @NotBlank(message = "Address is required")
        @Size(max = 255)
        String address,

        @Size(max = 255)
        String secondAddress,

        @NotBlank(message = "City is required")
        @Size(max = 255)
        String city,

        Double latitude,

        Double longitude,

        Set<Long> formatIds,

        @NotNull(message = "Room quantity is required")
        @PositiveOrZero(message = "Room quantity must be zero or positive")
        Integer roomQuantity,

        @Size(max = 1000)
        String description
) {
}
