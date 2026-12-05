package com.jg.sistema.show_time.infrastructure.persistence.repositories;

import com.jg.sistema.show_time.infrastructure.persistence.entities.ShowTimeEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PostgreSqlShowTimeRepository extends JpaRepository<ShowTimeEntity, UUID> {

    @Override
    @EntityGraph(attributePaths = {"movie", "cinemaRoom", "cinemaRoom.cinema", "cinemaRoom.cinema.formats", "format"})
    List<ShowTimeEntity> findAll();

    @Override
    @EntityGraph(attributePaths = {"movie", "cinemaRoom", "cinemaRoom.cinema", "format"})
    Page<ShowTimeEntity> findAll(Pageable pageable);

    @EntityGraph(attributePaths = {"movie", "cinemaRoom", "cinemaRoom.cinema", "format"})
    Page<ShowTimeEntity> findByEndTimeAfter(LocalDateTime now, Pageable pageable);

    @Override
    @EntityGraph(attributePaths = {"movie", "cinemaRoom", "cinemaRoom.cinema", "cinemaRoom.cinema.formats", "format"})
    Optional<ShowTimeEntity> findById(UUID id);

    @EntityGraph(attributePaths = {"movie", "cinemaRoom", "cinemaRoom.cinema", "cinemaRoom.cinema.formats", "format"})
    List<ShowTimeEntity> findByMovie_IdAndStartTimeAfter(UUID movieId, LocalDateTime time);

    @EntityGraph(attributePaths = {"movie", "cinemaRoom", "cinemaRoom.cinema", "cinemaRoom.cinema.formats", "format"})
    List<ShowTimeEntity> findByMovie_IdInAndStartTimeAfter(List<UUID> movieIds, LocalDateTime time);

    @Query("SELECT CASE WHEN COUNT(s) > 0 THEN true ELSE false END FROM ShowTimeEntity s " +
            "WHERE s.cinemaRoom.id = :cinemaRoomId " +
            "AND (:excludeId IS NULL OR s.id <> :excludeId) " +
            "AND s.startTime < :endTime " +
            "AND s.endTime > :startTime")
    boolean existsOverlappingShowTime(
            UUID cinemaRoomId,
            LocalDateTime startTime,
            LocalDateTime endTime,
            UUID excludeId
    );
}
