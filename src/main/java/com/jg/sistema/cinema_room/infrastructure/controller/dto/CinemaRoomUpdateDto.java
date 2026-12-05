package com.jg.sistema.cinema_room.infrastructure.controller.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CinemaRoomUpdateDto(@NotBlank @Size(max = 255) String name) {}
