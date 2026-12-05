package com.jg.sistema.payments.application;

import com.jg.sistema.payments.application.port.*;
import com.jg.sistema.payments.application.port.out.PaymentPersistencePort;
import com.jg.sistema.payments.application.port.out.PaymentPersistencePort.BookingPaymentState;
import com.jg.sistema.payments.application.port.out.PaymentPersistencePort.LockedBooking;
import com.jg.sistema.payments.application.port.out.PaymentPersistencePort.PaymentAttempt;
import com.jg.sistema.booking.application.port.out.BookingRepositoryPort;
import com.jg.sistema.booking.domain.model.Booking;
import com.jg.sistema.booking.domain.model.BookingStatus;
import com.jg.sistema.user.application.port.out.UserContextHolderPort;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.beans.factory.annotation.Value;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static org.springframework.http.HttpStatus.*;

/** External calls are outside transactions; durable attempts are retried with the same idempotency key. */
@Service @RequiredArgsConstructor @Slf4j
public class PaymentService implements PaymentOperations {
    private static final long BASE_BACKOFF_SECONDS = 30L;
    private static final long MAX_BACKOFF_SECONDS = 3600L;
    private static final int MAX_BACKOFF_EXPONENT = 7;

    private final PaymentPersistencePort persistence;
    private final PaymentGateway gateway;
    private final BookingRepositoryPort bookings;
    private final UserContextHolderPort current;
    private final Clock clock;
    @Value("${app.jobs-enabled:true}") private boolean jobsEnabled;
    @Value("${app.max-refund-generations:5}") private int maxRefundGenerations;
    public record CheckoutResponse(String sessionId,String url,LocalDateTime expiresAt) {}
    private LocalDateTime now() { return LocalDateTime.now(clock); }
    static Duration backoffDelay(int attempts) {
        int exp = Math.min(Math.max(attempts, 0), MAX_BACKOFF_EXPONENT);
        return Duration.ofSeconds(Math.min(BASE_BACKOFF_SECONDS << exp, MAX_BACKOFF_SECONDS));
    }
    private void scheduleBackoffLocked(UUID id, LockedBooking booking) {
        int nextAttempts = booking.reconcileAttempts() + 1;
        LocalDateTime nextAt = now().plus(backoffDelay(nextAttempts));
        persistence.scheduleBackoff(id, nextAttempts, nextAt);
    }
    private void recordReconcileFailure(UUID id) {
        persistence.inTransactionWithoutResult(() -> scheduleBackoffLocked(id, lock(id)));
    }
    private void resetBackoffLocked(UUID id) {
        persistence.resetBackoff(id);
    }
    private void reschedulePendingLocked(UUID id, LocalDateTime currentTime) {
        persistence.reschedulePending(id, currentTime.plusSeconds(BASE_BACKOFF_SECONDS));
    }
    private boolean isReconcileCandidate(LockedBooking b, PaymentAttempt a, LocalDateTime currentTime) {
        boolean expiredPending = "PENDING".equals(b.bookingStatus())
                && b.expiredAt() != null
                && !b.expiredAt().isAfter(currentTime);
        boolean pendingPayment = "CANCEL_PENDING".equals(b.paymentStatus())
                || "REFUND_PENDING".equals(b.paymentStatus());
        boolean staleCreating = a != null
                && "CREATING".equals(a.state())
                && !a.updatedAt().isAfter(currentTime.minusSeconds(30));
        return expiredPending || pendingPayment || staleCreating;
    }
    private void settleAfterReconcile(UUID id) {
        persistence.inTransactionWithoutResult(() -> {
            var b = lock(id);
            LocalDateTime currentTime = now();
            if (isReconcileCandidate(b, attempt(id), currentTime)) {
                LocalDateTime nextAt = b.nextReconcileAt();
                if (nextAt == null || !nextAt.isAfter(currentTime)) {
                    reschedulePendingLocked(id, currentTime);
                }
            } else {
                resetBackoffLocked(id);
            }
        });
    }
    private LockedBooking lock(UUID id) {
        return persistence.lockBooking(id)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Reservation not found"));
    }
    private void authorize(LockedBooking b) {
        if(current.getCurrentUserId()==null || (!current.isAdmin() && !current.getCurrentUserId().equals(b.userId())))
            throw new ResponseStatusException(FORBIDDEN,"Reservation belongs to another user");
    }
    private PaymentAttempt attempt(UUID booking) {
        return persistence.findAttemptByBookingId(booking).orElse(null);
    }
    public CheckoutResponse checkout(UUID id) {
        gateway.ensureConfigured();
        PaymentAttempt a=persistence.inTransaction(() -> {
            var b=lock(id);authorize(b);
            if(!"PENDING".equals(b.bookingStatus()) || !b.expiredAt().isAfter(now()))
                throw new ResponseStatusException(CONFLICT,"Reservation is not pending or has expired");
            PaymentAttempt existing=attempt(id);
            if(existing!=null) return existing;
            LocalDateTime start=persistence.findShowTimeStart(b.showTimeId());
            if(start.isBefore(now().plusMinutes(35)))
                throw new ResponseStatusException(CONFLICT,"Checkout requires at least 35 minutes before showtime");
            UUID aid=UUID.randomUUID();
            var expires=now().plusMinutes(31).withNano(0);
            var updatedAt=now();
            persistence.insertCreatingAttempt(aid,id,updatedAt,expires);
            return new PaymentAttempt(aid,id,null,"CREATING",expires,null,0,updatedAt);
        });
        var session=a.sessionId()==null?createSession(a):gateway.retrieve(a.sessionId());
        return new CheckoutResponse(session.id(),session.url(),LocalDateTime.ofInstant(session.expiresAt(),clock.getZone()));
    }
    private PaymentGateway.Checkout createSession(PaymentAttempt a) {
        BigDecimal total=persistence.findBookingTotal(a.bookingId());
        PaymentGateway.Checkout session;
        try { session=gateway.create(a.id(),a.bookingId(),total,a.checkoutExpiresAt().atZone(clock.getZone()).toInstant()); }
        catch (PaymentGateway.CreationRejected ex) {
            persistence.inTransactionWithoutResult(() -> {
                var b=lock(a.bookingId());
                persistence.markAttemptRejected(a.id(),now());
                if("PENDING".equals(b.bookingStatus())) persistence.markBookingExpiredAndFailed(a.bookingId());
                else persistence.markCancelPendingBookingUnpaid(a.bookingId());
                release(a.bookingId());
            });
            throw new ResponseStatusException(BAD_GATEWAY,"Checkout could not be created; reservation released",ex);
        }
        persistence.inTransactionWithoutResult(() -> {
            var b=lock(a.bookingId()); verify(session,a,b);
            persistence.markAttemptReady(a.id(),session.id(),session.url(),now());
            if("PENDING".equals(b.bookingStatus()))
                persistence.updateBookingExpiry(a.bookingId(),LocalDateTime.ofInstant(session.expiresAt(),clock.getZone()));
        });
        return session;
    }
    public Booking reconcile(UUID id) {
        persistence.inTransactionWithoutResult(() -> authorize(lock(id)));
        recover(id,false);
        Booking result=bookings.findById(id).orElseThrow();
        if(result.bookingStatus()!=BookingStatus.CONFIRMED)
            throw new ResponseStatusException(CONFLICT,"Stripe has not confirmed a payment for this reservation");
        return result;
    }
    public Booking cancel(UUID id) {
        persistence.inTransactionWithoutResult(() -> {
            var b=lock(id);authorize(b);
            if("USED".equals(b.bookingStatus())) throw new ResponseStatusException(CONFLICT,"Used reservation cannot be cancelled");
            LocalDateTime start=persistence.findShowTimeStart(b.showTimeId());
            if(!start.isAfter(now())) throw new ResponseStatusException(CONFLICT,"Showtime has already started");
            if(!List.of("PENDING","CONFIRMED","CANCELLED").contains(b.bookingStatus())) throw new ResponseStatusException(CONFLICT,"Reservation cannot be cancelled");
            PaymentAttempt existing=attempt(id);
            if(existing==null && ("PAID".equals(b.paymentStatus()) || "REFUND_PENDING".equals(b.paymentStatus()))) {
                throw new ResponseStatusException(CONFLICT,"Paid reservation without payment attempt requires manual refund");
            }
            if(!"CANCELLED".equals(b.bookingStatus()))
                persistence.markBookingCancelled(id,"PAID".equals(b.paymentStatus())?"REFUND_PENDING":"CANCEL_PENDING");
            if(existing==null && !"REFUNDED".equals(b.paymentStatus())) { release(id); persistence.markBookingUnpaid(id); }
        });
        try { recover(id,false); }
        catch (ResponseStatusException ex) { log.warn("Cancellation queued for reconciliation: {}",id); }
        return bookings.findById(id).orElseThrow();
    }
    public void webhook(String body,String signature) {
        var event=gateway.verify(body,signature);
        if(event.sessionId()==null || event.sessionId().isBlank()) return;
        var session=gateway.retrieve(event.sessionId());
        UUID id;
        try { id=UUID.fromString(session.bookingId()); }
        catch(Exception ex) { throw new ResponseStatusException(BAD_REQUEST,"Missing reservation metadata"); }
        persistence.inTransactionWithoutResult(() -> {
            var b=lock(id);
            if(persistence.hasProcessedEvent(event.id())) return;
            var a=attempt(id); if(a==null) throw new ResponseStatusException(CONFLICT,"Payment attempt is not yet available");
            apply(session,a,b);
            persistence.recordEvent(event.id(),now());
        });
        // Durable REFUND_PENDING is processed by the reconciler even if this process stops here.
    }
    private void verify(PaymentGateway.Checkout s,PaymentAttempt a,LockedBooking b) {
        if(!a.id().toString().equals(s.attemptId()) || !a.bookingId().toString().equals(s.bookingId())
                || !"pen".equalsIgnoreCase(s.currency()) || b.total().movePointRight(2).longValueExact()!=s.amount()
                || (a.sessionId()!=null && !a.sessionId().equals(s.id())))
            throw new ResponseStatusException(CONFLICT,"Stripe payment does not match the reservation");
    }
    private void apply(PaymentGateway.Checkout s,PaymentAttempt a,LockedBooking b) {
        verify(s,a,b);
        persistence.updateAttemptSessionAndIntent(a.id(),s.id(),s.paymentIntent(),now());
        if(s.paid()) {
            if("REFUNDED".equals(b.paymentStatus())) {
                resetBackoffLocked(a.bookingId());
                return;
            }
            if(List.of("CANCELLED","EXPIRED","REFUSED").contains(b.bookingStatus())) {
                if(!"REFUND_PENDING".equals(b.paymentStatus())) {
                    persistence.markBookingRefundPending(a.bookingId());
                }
            } else if("PENDING".equals(b.bookingStatus())) {
                long count=persistence.countSeatOccupations(a.bookingId());
                long details=persistence.countBookingDetails(a.bookingId());
                if(count!=details || count==0) {
                    persistence.markBookingCancelledForRefund(a.bookingId());
                } else persistence.markBookingConfirmedAndPaid(a.bookingId());
            } else if(!"REFUND_PENDING".equals(b.paymentStatus()) && !"CANCEL_PENDING".equals(b.paymentStatus())) {
                resetBackoffLocked(a.bookingId());
            }
        } else if("expired".equals(s.status())) {
            persistence.applyExpiredSessionToBooking(a.bookingId());
            release(a.bookingId());
        }
    }
    private void release(UUID id) { persistence.releaseSeats(id); }
    private void recover(UUID id,boolean expire) {
        PaymentAttempt a=attempt(id);
        if(a==null) {
            if(expire) persistence.inTransactionWithoutResult(() -> {
                var b=lock(id);
                if(attempt(id)==null && "PENDING".equals(b.bookingStatus()) && !b.expiredAt().isAfter(now())) {
                    persistence.markBookingExpired(id);release(id);
                } else if(!"PENDING".equals(b.bookingStatus()) && !"CANCEL_PENDING".equals(b.paymentStatus()) && !"REFUND_PENDING".equals(b.paymentStatus())) {
                    resetBackoffLocked(id);
                }
            });
            return;
        }
        var session=a.sessionId()==null?createSession(a):gateway.retrieve(a.sessionId());
        String bookingStatus=persistence.findBookingStatus(id);
        if("open".equals(session.status()) && (expire || "CANCELLED".equals(bookingStatus))) session=gateway.expire(session.id());
        final var resolved=session;
        persistence.inTransactionWithoutResult(() -> apply(resolved,attempt(id),lock(id)));
        BookingPaymentState bookingState=persistence.findBookingPaymentState(id);
        if("REFUND_PENDING".equals(bookingState.paymentStatus()) && session.paid()) {
            PaymentAttempt latest=attempt(id);
            if(latest==null) return;
            LocalDateTime nextAt=bookingState.nextReconcileAt();
            if(latest.refundId()==null) {
                if(latest.refundGeneration()>=maxRefundGenerations) {
                    log.error("Automatic refund generation cap ({}) reached for reservation {}; manual intervention required",maxRefundGenerations,id);
                    if(nextAt==null || !nextAt.isAfter(now())) {
                        recordReconcileFailure(id);
                    }
                    return;
                }
                if(latest.refundGeneration()>0 && nextAt!=null && nextAt.isAfter(now())) {
                    return;
                }
            }
            var refund=gateway.refund("refund:"+latest.id()+":"+latest.refundGeneration(),session.paymentIntent(),latest.refundId());
            persistence.inTransactionWithoutResult(() -> {
                var b=lock(id);
                if(!"REFUND_PENDING".equals(b.paymentStatus())) return;
                PaymentAttempt locked=attempt(id);
                if(locked==null || locked.refundGeneration()!=latest.refundGeneration()) return;
                if("succeeded".equals(refund.status())) {
                    persistence.markAttemptRefundState(locked.id(),refund.id(),"REFUNDED",now());
                    persistence.markBookingRefunded(id);
                    release(id);
                } else if("failed".equals(refund.status()) || "canceled".equals(refund.status())) {
                    int nextGeneration=locked.refundGeneration()+1;
                    persistence.markAttemptRefundRetry(locked.id(),nextGeneration,now());
                    scheduleBackoffLocked(id,b);
                    if(nextGeneration>=maxRefundGenerations) {
                        log.error("Automatic refund generation cap ({}) reached for reservation {}; manual intervention required",maxRefundGenerations,id);
                    }
                } else {
                    persistence.markAttemptRefundState(locked.id(),refund.id(),"REFUNDING",now());
                    reschedulePendingLocked(id,now());
                }
            });
        }
    }
    @Scheduled(fixedDelayString="${app.payment-reconcile-delay:30000}")
    public void reconcilePending() {
        if(!jobsEnabled) return;
        LocalDateTime currentTime=now();
        var ids=persistence.findReconcileCandidates(currentTime,currentTime.minusSeconds(30));
        for(UUID id:ids) {
            try {
                boolean expired=persistence.isBookingExpiredAt(id,now());
                recover(id,expired);
                settleAfterReconcile(id);
            } catch(Exception ex) {
                recordReconcileFailure(id);
                log.warn("Payment reconciliation will retry reservation {} ({})",id,ex.getClass().getSimpleName());
            }
        }
    }
}
