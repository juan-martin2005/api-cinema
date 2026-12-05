package com.jg.sistema.booking.application.port.in;

import com.jg.sistema.booking.domain.model.Booking;

import java.util.UUID;

public interface UseBookingUseCase {
    Booking markAsUsed(UUID id);
}
