package com.jg.sistema.cinema_room.infrastructure.controller.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import java.util.Locale;

public record SeatRequestDto(
        @NotBlank(message = "row letter of seat is required")
        @Pattern(regexp = "[A-Z]{1,3}") String rowLetter,
        @NotNull(message = "number of seat is required")
        @Positive Integer number,
        @NotNull(message = "position X of seat letter is required")
        @PositiveOrZero Integer posX,
        @NotNull(message = "position Y of seat letter is required")
        @PositiveOrZero Integer posY
) {
    public SeatRequestDto {
        if (rowLetter != null) rowLetter = rowLetter.strip().toUpperCase(Locale.ROOT);
    }
}
