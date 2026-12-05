package com.jg.sistema.show_time.application.port.out;

import com.jg.sistema.show_time.domain.model.ShowTime;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ShowTimeRepositoryPort {
    List<ShowTime> findAllShowTimes();
    Page<ShowTime> findPage(Pageable pageable);
    Page<ShowTime> findPageByEndTimeAfter(LocalDateTime now, Pageable pageable);
    List<ShowTime> findShowTimeMovieIdAndStarTimeAfter(UUID movie_id, LocalDateTime time);
    List<ShowTime> findShowTimesByMovieIdsAndStartTimeAfter(List<UUID> movieIds, LocalDateTime time);
    Optional<ShowTime> findShowTimeById(UUID id);
    void saveShowTime(ShowTime showTime);
    void deleteById(UUID id);
    boolean existsOverlappingShowTime(UUID cinemaRoomId, LocalDateTime startTime, LocalDateTime endTime, UUID excludeId);
}
