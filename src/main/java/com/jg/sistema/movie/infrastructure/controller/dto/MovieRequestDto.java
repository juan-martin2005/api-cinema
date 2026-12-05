package com.jg.sistema.movie.infrastructure.controller.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

public record MovieRequestDto(
        @NotBlank @Size(max = 255) String title,
        @NotBlank @Size(max = 255) String description,
        @NotBlank @Size(max = 255) String classification,
        @NotNull @Positive Integer duration,
        @NotBlank @Size(max = 255) String genre,
        Boolean isNewRelease,
        Boolean isPreSale,
        LocalDateTime openingDate
) {
    public MovieRequestDto(String title, String description, String classification, @Positive Integer duration, String genre) {
        this(title, description, classification, duration, genre, false, false, null);
    }
}
