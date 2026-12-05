package com.jg.sistema.payments.infrastructure.persistence;

import com.jg.sistema.payments.application.port.out.PaymentPersistencePort;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

@Repository
@RequiredArgsConstructor
public class JdbcPaymentPersistenceAdapter implements PaymentPersistencePort {

    private final JdbcTemplate jdbc;
    private final PlatformTransactionManager manager;

    @Override
    public <T> T inTransaction(Supplier<T> action) {
        return new TransactionTemplate(manager).execute(status -> action.get());
    }

    @Override
    public void inTransactionWithoutResult(Runnable action) {
        new TransactionTemplate(manager).executeWithoutResult(status -> action.run());
    }

    @Override
    public Optional<LockedBooking> lockBooking(UUID bookingId) {
        var rows = jdbc.queryForList("SELECT * FROM bookings WHERE id=? FOR UPDATE", bookingId);
        if (rows.isEmpty()) return Optional.empty();
        var p = rows.getFirst();
        return Optional.of(new LockedBooking(
                (UUID) p.get("id"),
                (UUID) p.get("user_id"),
                (UUID) p.get("show_time_entity_id"),
                (String) p.get("booking_status"),
                (String) p.get("payment_status"),
                (BigDecimal) p.get("total"),
                date(p.get("expired_at")),
                ((Number) p.get("reconcile_attempts")).intValue(),
                date(p.get("next_reconcile_at"))
        ));
    }

    @Override
    public Optional<PaymentAttempt> findAttemptByBookingId(UUID bookingId) {
        var rows = jdbc.queryForList("SELECT * FROM payment_attempts WHERE booking_id=?", bookingId);
        if (rows.isEmpty()) return Optional.empty();
        var p = rows.getFirst();
        return Optional.of(new PaymentAttempt(
                (UUID) p.get("id"),
                bookingId,
                (String) p.get("session_id"),
                (String) p.get("state"),
                date(p.get("checkout_expires_at")),
                (String) p.get("refund_id"),
                ((Number) p.get("refund_generation")).intValue(),
                date(p.get("updated_at"))
        ));
    }

    @Override
    public LocalDateTime findShowTimeStart(UUID showTimeId) {
        return jdbc.queryForObject("SELECT start_time FROM show_times WHERE id=?", LocalDateTime.class, showTimeId);
    }

    @Override
    public void insertCreatingAttempt(UUID attemptId, UUID bookingId, LocalDateTime updatedAt, LocalDateTime checkoutExpiresAt) {
        jdbc.update("INSERT INTO payment_attempts(id,booking_id,state,updated_at,checkout_expires_at) VALUES (?,?,'CREATING',?,?)", attemptId, bookingId, updatedAt, checkoutExpiresAt);
    }

    @Override
    public BigDecimal findBookingTotal(UUID bookingId) {
        return jdbc.queryForObject("SELECT total FROM bookings WHERE id=?", BigDecimal.class, bookingId);
    }

    @Override
    public void markAttemptRejected(UUID attemptId, LocalDateTime updatedAt) {
        jdbc.update("UPDATE payment_attempts SET state='REJECTED',updated_at=? WHERE id=?", updatedAt, attemptId);
    }

    @Override
    public void markBookingExpiredAndFailed(UUID bookingId) {
        jdbc.update("UPDATE bookings SET booking_status='EXPIRED',payment_status='FAILED',reconcile_attempts=0,next_reconcile_at=NULL WHERE id=?", bookingId);
    }

    @Override
    public void markCancelPendingBookingUnpaid(UUID bookingId) {
        jdbc.update("UPDATE bookings SET payment_status='UNPAID',reconcile_attempts=0,next_reconcile_at=NULL WHERE id=? AND payment_status='CANCEL_PENDING'", bookingId);
    }

    @Override
    public void markAttemptReady(UUID attemptId, String sessionId, String checkoutUrl, LocalDateTime updatedAt) {
        jdbc.update("UPDATE payment_attempts SET session_id=?,checkout_url=?,state='READY',updated_at=?,last_error=NULL WHERE id=?", sessionId, checkoutUrl, updatedAt, attemptId);
    }

    @Override
    public void updateBookingExpiry(UUID bookingId, LocalDateTime expiredAt) {
        jdbc.update("UPDATE bookings SET expired_at=?,reconcile_attempts=0,next_reconcile_at=NULL WHERE id=?", expiredAt, bookingId);
    }

    @Override
    public void markBookingCancelled(UUID bookingId, String paymentStatus) {
        jdbc.update("UPDATE bookings SET booking_status='CANCELLED',payment_status=?,reconcile_attempts=0,next_reconcile_at=NULL WHERE id=?", paymentStatus, bookingId);
    }

    @Override
    public void markBookingUnpaid(UUID bookingId) {
        jdbc.update("UPDATE bookings SET payment_status='UNPAID',reconcile_attempts=0,next_reconcile_at=NULL WHERE id=?", bookingId);
    }

    @Override
    public boolean hasProcessedEvent(String eventId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM payment_events WHERE event_id=?", Long.class, eventId) > 0;
    }

    @Override
    public void recordEvent(String eventId, LocalDateTime processedAt) {
        jdbc.update("INSERT INTO payment_events(event_id,processed_at) VALUES (?,?)", eventId, processedAt);
    }

    @Override
    public void updateAttemptSessionAndIntent(UUID attemptId, String sessionId, String paymentIntentId, LocalDateTime updatedAt) {
        jdbc.update("UPDATE payment_attempts SET session_id=?,payment_intent_id=?,updated_at=? WHERE id=?", sessionId, paymentIntentId, updatedAt, attemptId);
    }

    @Override
    public void markBookingRefundPending(UUID bookingId) {
        jdbc.update("UPDATE bookings SET payment_status='REFUND_PENDING',reconcile_attempts=0,next_reconcile_at=NULL WHERE id=?", bookingId);
    }

    @Override
    public long countSeatOccupations(UUID bookingId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM seat_occupations WHERE booking_id=?", Long.class, bookingId);
    }

    @Override
    public long countBookingDetails(UUID bookingId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM booking_details WHERE booking_id=?", Long.class, bookingId);
    }

    @Override
    public void markBookingCancelledForRefund(UUID bookingId) {
        jdbc.update("UPDATE bookings SET booking_status='CANCELLED',payment_status='REFUND_PENDING',reconcile_attempts=0,next_reconcile_at=NULL WHERE id=?", bookingId);
    }

    @Override
    public void markBookingConfirmedAndPaid(UUID bookingId) {
        jdbc.update("UPDATE bookings SET booking_status='CONFIRMED',payment_status='PAID',reconcile_attempts=0,next_reconcile_at=NULL WHERE id=?", bookingId);
    }

    @Override
    public void applyExpiredSessionToBooking(UUID bookingId) {
        jdbc.update("UPDATE bookings SET booking_status=CASE WHEN booking_status='PENDING' THEN 'EXPIRED' ELSE booking_status END,payment_status=CASE WHEN payment_status='CANCEL_PENDING' THEN 'UNPAID' ELSE payment_status END,reconcile_attempts=CASE WHEN payment_status='REFUND_PENDING' THEN reconcile_attempts ELSE 0 END,next_reconcile_at=CASE WHEN payment_status='REFUND_PENDING' THEN next_reconcile_at ELSE NULL END WHERE id=?", bookingId);
    }

    @Override
    public void releaseSeats(UUID bookingId) {
        jdbc.update("DELETE FROM seat_occupations WHERE booking_id=?", bookingId);
    }

    @Override
    public void markBookingExpired(UUID bookingId) {
        jdbc.update("UPDATE bookings SET booking_status='EXPIRED',reconcile_attempts=0,next_reconcile_at=NULL WHERE id=?", bookingId);
    }

    @Override
    public String findBookingStatus(UUID bookingId) {
        return jdbc.queryForObject("SELECT booking_status FROM bookings WHERE id=?", String.class, bookingId);
    }

    @Override
    public BookingPaymentState findBookingPaymentState(UUID bookingId) {
        var row = jdbc.queryForMap("SELECT payment_status,next_reconcile_at FROM bookings WHERE id=?", bookingId);
        return new BookingPaymentState((String) row.get("payment_status"), date(row.get("next_reconcile_at")));
    }

    @Override
    public void markAttemptRefundState(UUID attemptId, String refundId, String state, LocalDateTime updatedAt) {
        jdbc.update("UPDATE payment_attempts SET refund_id=?,state=?,updated_at=? WHERE id=?", refundId, state, updatedAt, attemptId);
    }

    @Override
    public void markBookingRefunded(UUID bookingId) {
        jdbc.update("UPDATE bookings SET payment_status='REFUNDED',reconcile_attempts=0,next_reconcile_at=NULL WHERE id=?", bookingId);
    }

    @Override
    public void markAttemptRefundRetry(UUID attemptId, int nextGeneration, LocalDateTime updatedAt) {
        jdbc.update("UPDATE payment_attempts SET refund_id=NULL,refund_generation=?,state='REFUND_RETRY',updated_at=? WHERE id=?", nextGeneration, updatedAt, attemptId);
    }

    @Override
    public void scheduleBackoff(UUID bookingId, int nextAttempts, LocalDateTime nextReconcileAt) {
        jdbc.update("UPDATE bookings SET reconcile_attempts=?,next_reconcile_at=? WHERE id=?", nextAttempts, nextReconcileAt, bookingId);
    }

    @Override
    public void resetBackoff(UUID bookingId) {
        jdbc.update("UPDATE bookings SET reconcile_attempts=0,next_reconcile_at=NULL WHERE id=?", bookingId);
    }

    @Override
    public void reschedulePending(UUID bookingId, LocalDateTime nextReconcileAt) {
        jdbc.update("UPDATE bookings SET reconcile_attempts=0,next_reconcile_at=? WHERE id=?", nextReconcileAt, bookingId);
    }

    @Override
    public List<UUID> findReconcileCandidates(LocalDateTime currentTime, LocalDateTime staleCreatingCutoff) {
        return jdbc.queryForList(
                "SELECT b.id FROM bookings b LEFT JOIN payment_attempts p ON p.booking_id=b.id "
                        + "WHERE ((b.booking_status='PENDING' AND b.expired_at<=?) "
                        + "OR b.payment_status IN ('CANCEL_PENDING','REFUND_PENDING') "
                        + "OR (p.state='CREATING' AND p.updated_at<=?)) "
                        + "AND (b.next_reconcile_at IS NULL OR b.next_reconcile_at<=?) "
                        + "ORDER BY b.next_reconcile_at NULLS FIRST, b.creat_at LIMIT 100",
                UUID.class, currentTime, staleCreatingCutoff, currentTime);
    }

    @Override
    public boolean isBookingExpiredAt(UUID bookingId, LocalDateTime currentTime) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT expired_at<=? FROM bookings WHERE id=?", Boolean.class, currentTime, bookingId));
    }

    private static LocalDateTime date(Object value) {
        if (value == null) return null;
        return value instanceof LocalDateTime t ? t : ((Timestamp) value).toLocalDateTime();
    }
}
