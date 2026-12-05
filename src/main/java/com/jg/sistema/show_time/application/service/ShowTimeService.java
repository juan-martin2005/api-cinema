package com.jg.sistema.show_time.application.service;

import com.jg.sistema.cinema.application.port.out.FormatRepositoryPort;
import com.jg.sistema.cinema.domain.exception.FormatNotFoundException;
import com.jg.sistema.cinema_room.application.port.out.CinemaRoomRepositoryPort;
import com.jg.sistema.cinema_room.domain.exception.CinemaRoomNotFoundException;
import com.jg.sistema.cinema_room.domain.model.CinemaRoom;
import com.jg.sistema.movie.application.port.out.MovieRepositoryPort;
import com.jg.sistema.movie.domain.exception.MovieNotFoundException;
import com.jg.sistema.movie.domain.model.Movie;
import com.jg.sistema.shared.application.port.CoordinationPort;
import com.jg.sistema.show_time.application.port.in.CreateShowTimeUseCase;
import com.jg.sistema.show_time.application.port.in.DeleteShowTimeUseCase;
import com.jg.sistema.show_time.application.port.in.GetShowTimeUseCase;
import com.jg.sistema.show_time.application.port.in.UpdateShowTimeUseCase;
import com.jg.sistema.show_time.application.port.out.ShowTimeRepositoryPort;
import com.jg.sistema.show_time.domain.exception.InvalidTimeException;
import com.jg.sistema.show_time.domain.exception.ShowTimeAlreadyExistException;
import com.jg.sistema.show_time.domain.exception.ShowTimeNotFoundException;
import com.jg.sistema.show_time.domain.model.ShowTime;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ShowTimeService implements GetShowTimeUseCase, CreateShowTimeUseCase, UpdateShowTimeUseCase, DeleteShowTimeUseCase {

    private final ShowTimeRepositoryPort showTimeRepositoryPort;
    private final MovieRepositoryPort movieRepositoryPort;
    private final CinemaRoomRepositoryPort cinemaRoomRepositoryPort;
    private final FormatRepositoryPort formats;
    private final CoordinationPort coordination;
    private final Clock clock;

    @Override
    @Transactional(readOnly = true)
    public List<ShowTime> getAllShowTimes() {
        return showTimeRepositoryPort.findAllShowTimes();
    }

    @Override
    @Transactional(readOnly = true)
    public Page<ShowTime> getShowTimesPage(Pageable pageable, boolean includePast) {
        if (includePast) {
            return showTimeRepositoryPort.findPage(pageable);
        }
        return showTimeRepositoryPort.findPageByEndTimeAfter(LocalDateTime.now(clock), pageable);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ShowTime> getShowTimeByMovieIdAndStartTimeAfter(UUID movieId, LocalDateTime time) {
        return showTimeRepositoryPort.findShowTimeMovieIdAndStarTimeAfter(movieId, time);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ShowTime> getShowTimesByMovieIdsAndStartTimeAfter(List<UUID> movieIds, LocalDateTime time) {
        if (movieIds == null || movieIds.isEmpty()) {
            return Collections.emptyList();
        }
        return showTimeRepositoryPort.findShowTimesByMovieIdsAndStartTimeAfter(movieIds, time);
    }

    @Override
    @Transactional(readOnly = true)
    public ShowTime getShowTimedById(UUID id) {
        return showTimeRepositoryPort.findShowTimeById(id)
                .orElseThrow(() -> new ShowTimeNotFoundException("ShowTime not found with id: " + id));
    }


    @Override
    @Transactional
    public void createShowTime(ShowTime showTime) {
        UUID movieId = showTime.movie().id();
        UUID roomId = showTime.cinemaRoom().id();
        movieRepositoryPort.findAuthoritativeById(movieId)
                .orElseThrow(() -> new MovieNotFoundException("Movie not found with id: " + movieId));
        cinemaRoomRepositoryPort.findById(roomId)
                .orElseThrow(() -> new CinemaRoomNotFoundException("Cinema room not found with id: " + roomId));
        coordination.lockMovie(movieId);
        coordination.lockRoom(roomId);
        validateFuture(showTime.startTime());
        Movie movie = movieRepositoryPort.findAuthoritativeById(movieId)
                .orElseThrow(() -> new MovieNotFoundException("Movie not found with id: " + movieId));
        CinemaRoom cinemaRoom = cinemaRoomRepositoryPort.findById(roomId)
                .orElseThrow(() -> new CinemaRoomNotFoundException("Cinema room not found with id: " + roomId));

        LocalDateTime startTime = showTime.startTime();
        LocalDateTime endTime = startTime.plusMinutes(movie.duration());

        validateShowTimeOverlap(cinemaRoom.id(), startTime, endTime, null);

        ShowTime resolved = withFormat(showTime, cinemaRoom);
        ShowTime createdShowTime = resolved.create(
                movie,
                cinemaRoom,
                startTime
        );
        showTimeRepositoryPort.saveShowTime(createdShowTime);
    }

    @Override
    @Transactional
    public void updateShowTime(UUID id, ShowTime showTime) {
        ShowTime existing = showTimeRepositoryPort.findShowTimeById(id)
                .orElseThrow(() -> new ShowTimeNotFoundException("ShowTime not found with id: " + id));
        coordination.lockShowTime(id);
        if (coordination.hasBookings(id)) throw new ShowTimeAlreadyExistException("Cannot reschedule a showtime with active reservations");

        UUID movieId = (showTime.movie() != null && showTime.movie().id() != null)
                ? showTime.movie().id()
                : existing.movie().id();
        UUID roomId = (showTime.cinemaRoom() != null && showTime.cinemaRoom().id() != null)
                ? showTime.cinemaRoom().id()
                : existing.cinemaRoom().id();
        LocalDateTime startTime = showTime.startTime() != null ? showTime.startTime() : existing.startTime();

        validateFuture(startTime);

        Movie movie = movieRepositoryPort.findAuthoritativeById(movieId)
                .orElseThrow(() -> new MovieNotFoundException("Movie not found with id: " + movieId));
        CinemaRoom cinemaRoom = cinemaRoomRepositoryPort.findById(roomId)
                .orElseThrow(() -> new CinemaRoomNotFoundException("Cinema room not found with id: " + roomId));

        coordination.lockMovie(movieId);
        coordination.lockRoom(roomId);
        movie = movieRepositoryPort.findAuthoritativeById(movieId)
                .orElseThrow(() -> new MovieNotFoundException("Movie not found with id: " + movieId));
        cinemaRoom = cinemaRoomRepositoryPort.findById(roomId)
                .orElseThrow(() -> new CinemaRoomNotFoundException("Cinema room not found with id: " + roomId));

        LocalDateTime endTime = startTime.plusMinutes(movie.duration());

        validateShowTimeOverlap(cinemaRoom.id(), startTime, endTime, id);

        ShowTime formatSource = (showTime.format() != null && showTime.format().id() != null) ? showTime : existing;
        ShowTime resolved = withFormat(formatSource, cinemaRoom);
        ShowTime updatedShowTime = new ShowTime(id, movie, cinemaRoom, startTime, endTime, resolved.format());
        showTimeRepositoryPort.saveShowTime(updatedShowTime);
    }

    @Override
    @Transactional
    public void deleteShowTime(UUID id) {
        showTimeRepositoryPort.findShowTimeById(id)
                .orElseThrow(() -> new ShowTimeNotFoundException("ShowTime not found with id: " + id));
        coordination.lockShowTime(id);
        if (coordination.hasBookings(id) || coordination.hasAnyBookings(id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cannot delete showtime with associated bookings");
        }
        showTimeRepositoryPort.deleteById(id);
    }

    private void validateFuture(LocalDateTime start) {
        if (start == null || !start.isAfter(LocalDateTime.now(clock))) throw new InvalidTimeException("Showtime must be in the future");
    }
    private ShowTime withFormat(ShowTime showTime, CinemaRoom room) {
        var format = formats.findById(showTime.format().id()).orElseThrow(() -> new FormatNotFoundException("Format not found"));
        if (room.cinema().formats().stream().noneMatch(f -> f.id().equals(format.id()))) throw new InvalidTimeException("Format is not available in this cinema");
        return new ShowTime(showTime.id(), showTime.movie(), room, showTime.startTime(), showTime.endTime(), format);
    }

    private void validateShowTimeOverlap(UUID cinemaRoomId, LocalDateTime startTime, LocalDateTime endTime, UUID excludeId) {
        boolean existsOverlap = showTimeRepositoryPort.existsOverlappingShowTime(cinemaRoomId, startTime, endTime, excludeId);
        if (existsOverlap) {
            throw new ShowTimeAlreadyExistException("There is already a showtime scheduled in this cinema room that overlaps with the selected time interval.");
        }
    }
}
