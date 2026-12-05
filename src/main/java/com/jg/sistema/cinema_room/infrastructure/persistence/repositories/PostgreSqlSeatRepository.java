package com.jg.sistema.cinema_room.infrastructure.persistence.repositories;

import com.jg.sistema.cinema_room.infrastructure.persistence.entities.SeatEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface PostgreSqlSeatRepository extends JpaRepository<SeatEntity, UUID> {
    List<SeatEntity> findByRoomIdOrderByRowAscNumberAsc(UUID cinemaRoomId);

    @Modifying
    @Query("DELETE FROM SeatEntity s WHERE s.room.id = :roomId")
    void deleteByRoomId(@Param("roomId") UUID cinemaRoomId);
}
