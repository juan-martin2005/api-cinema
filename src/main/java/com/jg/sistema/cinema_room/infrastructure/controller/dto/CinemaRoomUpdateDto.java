package com.jg.sistema.cinema_room.infrastructure.controller.dto;

import jakarta.validation.constraints.NotBlank;

public record CinemaRoomUpdateDto(@NotBlank String name) {}
