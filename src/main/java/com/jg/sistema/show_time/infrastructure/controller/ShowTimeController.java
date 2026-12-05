package com.jg.sistema.show_time.infrastructure.controller;

import com.jg.sistema.shared.infrastructure.controller.dto.ApiResponseDTO;
import com.jg.sistema.show_time.application.port.in.CreateShowTimeUseCase;
import com.jg.sistema.show_time.application.port.in.DeleteShowTimeUseCase;
import com.jg.sistema.show_time.application.port.in.GetShowTimeUseCase;
import com.jg.sistema.show_time.application.port.in.UpdateShowTimeUseCase;
import com.jg.sistema.show_time.infrastructure.controller.dto.ShowTimeRequestDto;
import com.jg.sistema.show_time.infrastructure.controller.dto.ShowTimeResponseDto;
import com.jg.sistema.show_time.infrastructure.persistence.mapper.ShowTimeMapper;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/show-times")
public class ShowTimeController {
    private final Clock clock;

    private final GetShowTimeUseCase getShowTimeUseCase;
    private final CreateShowTimeUseCase createShowTimeUseCase;
    private final UpdateShowTimeUseCase updateShowTimeUseCase;
    private final DeleteShowTimeUseCase deleteShowTimeUseCase;

    @Deprecated
    @Operation(
            deprecated = true,
            summary = "Get all showtimes (deprecated)",
            description = "Deprecated: returns all showtimes including past ones without pagination. Use GET /api/show-times/paginated instead."
    )
    @GetMapping
    public List<ShowTimeResponseDto> getAllShowTimes() {
        return getShowTimeUseCase.getAllShowTimes().stream().map(ShowTimeMapper::toResponse).collect(Collectors.toList());
    }

    @Operation(
            summary = "Get paginated showtimes",
            description = "Retrieve paginated showtimes ordered by start time. By default returns only future showtimes (endTime > now); set includePast=true to include past showtimes."
    )
    @GetMapping("/paginated")
    public PagedModel<ShowTimeResponseDto> getShowTimesPaginated(
            @RequestParam(defaultValue = "0", required = false) Integer page,
            @RequestParam(defaultValue = "15", required = false) Integer size,
            @RequestParam(defaultValue = "false", required = false) boolean includePast) {
        if (page == null || size == null || page < 0 || size < 1 || size > 100) {
            throw new IllegalArgumentException("Invalid page or size");
        }
        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Order.asc("startTime"), Sort.Order.asc("id")));
        Page<ShowTimeResponseDto> showTimes = getShowTimeUseCase
                .getShowTimesPage(pageable, includePast)
                .map(ShowTimeMapper::toResponse);
        return new PagedModel<>(showTimes);
    }

    @GetMapping("/movie")
    public List<ShowTimeResponseDto> getAllShowTimesByMovie(@RequestParam UUID movieId) {
        return getShowTimeUseCase.getShowTimeByMovieIdAndStartTimeAfter(movieId, LocalDateTime.now(clock)).stream().map(ShowTimeMapper::toResponse).collect(Collectors.toList());
    }

    @GetMapping("/{id}")
    public ShowTimeResponseDto getShowTimeById(@PathVariable UUID id) {
        return ShowTimeMapper.toResponse(getShowTimeUseCase.getShowTimedById(id));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('ADMIN')")
    public ResponseEntity<?> createShowTime(@Valid @RequestBody ShowTimeRequestDto req) {
        createShowTimeUseCase.createShowTime(ShowTimeMapper.toDomain(req));
        return ResponseEntity.status(HttpStatus.CREATED).body(new ApiResponseDTO("Show time created successfully", true));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('ADMIN')")
    public ResponseEntity<?> updateShowTime(@PathVariable UUID id, @Valid @RequestBody ShowTimeRequestDto req) {
        updateShowTimeUseCase.updateShowTime(id, ShowTimeMapper.toDomain(req));
        return ResponseEntity.ok(new ApiResponseDTO("Show time updated successfully", true));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('ADMIN')")
    public ResponseEntity<?> deleteShowTime(@PathVariable UUID id) {
        deleteShowTimeUseCase.deleteShowTime(id);
        return ResponseEntity.ok(new ApiResponseDTO("Show time deleted successfully", true));
    }
}
