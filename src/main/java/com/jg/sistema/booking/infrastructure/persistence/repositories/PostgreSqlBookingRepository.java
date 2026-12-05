package com.jg.sistema.booking.infrastructure.persistence.repositories;

import com.jg.sistema.booking.domain.model.BookingStatus;
import com.jg.sistema.booking.domain.model.PaymentStatus;
import com.jg.sistema.booking.infrastructure.persistence.entities.BookingEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PostgreSqlBookingRepository extends JpaRepository<BookingEntity, UUID> {
    @Override
    @EntityGraph(attributePaths = "details")
    Optional<BookingEntity> findById(UUID id);

    @Override
    @EntityGraph(attributePaths = "details")
    List<BookingEntity> findAll();

    @EntityGraph(attributePaths = "details")
    Optional<BookingEntity> findByCode(String code);

    @EntityGraph(attributePaths = "details")
    List<BookingEntity> findByUserIdOrderByCreatAtDesc(UUID userId);

    Page<BookingEntity> findByUserId(UUID userId, Pageable pageable);
    boolean existsByCode(String code);

    @Query(value = "SELECT CONCAT(s.\"row\",s.number) FROM seat_occupations o JOIN seats s ON s.id=o.seat_id WHERE o.show_time_id=:showTimeId", nativeQuery = true)
    List<String> findOccupiedSeatLabels(@Param("showTimeId") UUID showTimeId, @Param("now") LocalDateTime now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE BookingEntity b SET b.bookingStatus = :newStatus WHERE b.id = :id AND b.bookingStatus = :expectedBookingStatus AND b.paymentStatus = :expectedPaymentStatus")
    int updateStatusIfMatches(
            @Param("id") UUID id,
            @Param("newStatus") BookingStatus newStatus,
            @Param("expectedBookingStatus") BookingStatus expectedBookingStatus,
            @Param("expectedPaymentStatus") PaymentStatus expectedPaymentStatus
    );
}
