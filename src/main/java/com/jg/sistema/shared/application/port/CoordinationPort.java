package com.jg.sistema.shared.application.port;
import java.util.*;
public interface CoordinationPort {
    void lockShowTime(UUID id);
    void lockRoom(UUID id);
    void lockMovie(UUID id);
    boolean lockBooking(UUID id);
    void occupy(UUID showTime, List<UUID> seats, UUID booking);
    boolean hasBookings(UUID showTime);
    boolean hasAnyBookings(UUID showTime);
    boolean hasFutureShowTimes(UUID movie);
    boolean hasAnyShowTimesForMovie(UUID movie);
    boolean hasShowTimesForRoom(UUID room);
    int countActivePendingBookings(UUID userId, UUID showTimeId);
}
