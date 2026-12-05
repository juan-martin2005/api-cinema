package com.jg.sistema.booking.infrastructure.persistence;

import com.jg.sistema.booking.application.port.out.BookingRepositoryPort;
import com.jg.sistema.booking.domain.model.Booking;
import com.jg.sistema.booking.domain.model.BookingStatus;
import com.jg.sistema.booking.domain.model.PaymentStatus;
import com.jg.sistema.booking.infrastructure.persistence.entities.BookingEntity;
import com.jg.sistema.booking.infrastructure.persistence.mapper.BookingMapper;
import com.jg.sistema.booking.infrastructure.persistence.repositories.PostgreSqlBookingRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Transactional(readOnly = true)
@Repository
@RequiredArgsConstructor
public class JpaBookingRepository implements BookingRepositoryPort {

    private final PostgreSqlBookingRepository postgreSqlBookingRepository;
    public Page<Booking> findPage(Pageable pageable) { return postgreSqlBookingRepository.findAll(pageable).map(BookingMapper::toDomain); }

    @Override
    @Transactional
    public Booking save(Booking booking) {
        BookingEntity entity = BookingMapper.toEntity(booking);
        BookingEntity saved = postgreSqlBookingRepository.saveAndFlush(entity);
        return BookingMapper.toDomain(saved);
    }

    @Override
    public Optional<Booking> findById(UUID id) {
        return postgreSqlBookingRepository.findById(id)
                .map(BookingMapper::toDomain);
    }

    @Override
    public Optional<Booking> findByCode(String code) {
        return postgreSqlBookingRepository.findByCode(code)
                .map(BookingMapper::toDomain);
    }

    @Override
    public List<Booking> findAll() {
        return postgreSqlBookingRepository.findAll().stream()
                .map(BookingMapper::toDomain)
                .collect(Collectors.toList());
    }



    @Override
    public List<Booking> findByUserId(UUID userId) {
        return postgreSqlBookingRepository.findByUserIdOrderByCreatAtDesc(userId).stream()
                .map(BookingMapper::toDomain)
                .collect(Collectors.toList());
    }

    @Override
    public Page<Booking> findPageByUserId(UUID userId, Pageable pageable) {
        return postgreSqlBookingRepository.findByUserId(userId, pageable)
                .map(BookingMapper::toDomain);
    }

    @Override
    public List<String> findOccupiedSeatLabelsByShowTimeId(UUID showTimeId, LocalDateTime now) {
        return postgreSqlBookingRepository.findOccupiedSeatLabels(showTimeId, now);
    }

    @Override
    public boolean existsByCode(String code) {
        return postgreSqlBookingRepository.existsByCode(code);
    }

    @Override
    @Transactional
    public int updateStatusIfMatches(UUID id, BookingStatus newStatus, BookingStatus expectedBookingStatus, PaymentStatus expectedPaymentStatus) {
        return postgreSqlBookingRepository.updateStatusIfMatches(id, newStatus, expectedBookingStatus, expectedPaymentStatus);
    }
}
