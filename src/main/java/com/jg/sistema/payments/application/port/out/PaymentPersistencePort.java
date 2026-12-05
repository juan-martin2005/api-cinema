package com.jg.sistema.payments.application.port.out;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

public interface PaymentPersistencePort {

    record LockedBooking(
            UUID id,
            UUID userId,
            UUID showTimeId,
            String bookingStatus,
            String paymentStatus,
            BigDecimal total,
            LocalDateTime expiredAt,
            int reconcileAttempts,
            LocalDateTime nextReconcileAt
    ) {}

    record PaymentAttempt(
            UUID id,
            UUID bookingId,
            String sessionId,
            String state,
            LocalDateTime checkoutExpiresAt,
            String refundId,
            int refundGeneration,
            LocalDateTime updatedAt
    ) {}

    record BookingPaymentState(
            String paymentStatus,
            LocalDateTime nextReconcileAt
    ) {}

    <T> T inTransaction(Supplier<T> action);

    void inTransactionWithoutResult(Runnable action);

    Optional<LockedBooking> lockBooking(UUID bookingId);

    Optional<PaymentAttempt> findAttemptByBookingId(UUID bookingId);

    LocalDateTime findShowTimeStart(UUID showTimeId);

    void insertCreatingAttempt(UUID attemptId, UUID bookingId, LocalDateTime updatedAt, LocalDateTime checkoutExpiresAt);

    BigDecimal findBookingTotal(UUID bookingId);

    void markAttemptRejected(UUID attemptId, LocalDateTime updatedAt);

    void markBookingExpiredAndFailed(UUID bookingId);

    void markCancelPendingBookingUnpaid(UUID bookingId);

    void markAttemptReady(UUID attemptId, String sessionId, String checkoutUrl, LocalDateTime updatedAt);

    void updateBookingExpiry(UUID bookingId, LocalDateTime expiredAt);

    void markBookingCancelled(UUID bookingId, String paymentStatus);

    void markBookingUnpaid(UUID bookingId);

    boolean hasProcessedEvent(String eventId);

    void recordEvent(String eventId, LocalDateTime processedAt);

    void updateAttemptSessionAndIntent(UUID attemptId, String sessionId, String paymentIntentId, LocalDateTime updatedAt);

    void markBookingRefundPending(UUID bookingId);

    long countSeatOccupations(UUID bookingId);

    long countBookingDetails(UUID bookingId);

    void markBookingCancelledForRefund(UUID bookingId);

    void markBookingConfirmedAndPaid(UUID bookingId);

    void applyExpiredSessionToBooking(UUID bookingId);

    void releaseSeats(UUID bookingId);

    void markBookingExpired(UUID bookingId);

    String findBookingStatus(UUID bookingId);

    BookingPaymentState findBookingPaymentState(UUID bookingId);

    void markAttemptRefundState(UUID attemptId, String refundId, String state, LocalDateTime updatedAt);

    void markBookingRefunded(UUID bookingId);

    void markAttemptRefundRetry(UUID attemptId, int nextGeneration, LocalDateTime updatedAt);

    void scheduleBackoff(UUID bookingId, int nextAttempts, LocalDateTime nextReconcileAt);

    void resetBackoff(UUID bookingId);

    void reschedulePending(UUID bookingId, LocalDateTime nextReconcileAt);

    List<UUID> findReconcileCandidates(LocalDateTime currentTime, LocalDateTime staleCreatingCutoff);

    boolean isBookingExpiredAt(UUID bookingId, LocalDateTime currentTime);
}
