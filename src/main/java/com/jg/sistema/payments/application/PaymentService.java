package com.jg.sistema.payments.application;

import com.jg.sistema.payments.application.port.*;
import com.jg.sistema.booking.application.port.out.BookingRepositoryPort;
import com.jg.sistema.booking.domain.model.Booking;
import com.jg.sistema.booking.domain.model.BookingStatus;
import com.jg.sistema.user.application.port.out.UserContextHolderPort;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.beans.factory.annotation.Value;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import static org.springframework.http.HttpStatus.*;

/** External calls are outside transactions; durable attempts are retried with the same idempotency key. */
@Service @RequiredArgsConstructor @Slf4j
public class PaymentService implements PaymentOperations {
    private static final long BASE_BACKOFF_SECONDS = 30L;
    private static final long MAX_BACKOFF_SECONDS = 3600L;
    private static final int MAX_BACKOFF_EXPONENT = 7;

    private final JdbcTemplate jdbc;
    private final PlatformTransactionManager manager;
    private final PaymentGateway gateway;
    private final BookingRepositoryPort bookings;
    private final UserContextHolderPort current;
    private final Clock clock;
    @Value("${app.jobs-enabled:true}") private boolean jobsEnabled;
    @Value("${app.max-refund-generations:5}") private int maxRefundGenerations;
    public record CheckoutResponse(String sessionId,String url,LocalDateTime expiresAt) {}
    private record Attempt(UUID id,UUID booking,String session,String state,LocalDateTime expires,String refund,int generation,LocalDateTime updatedAt) {}
    private TransactionTemplate tx() { return new TransactionTemplate(manager); }
    private LocalDateTime now() { return LocalDateTime.now(clock); }
    static Duration backoffDelay(int attempts) {
        int exp = Math.min(Math.max(attempts, 0), MAX_BACKOFF_EXPONENT);
        return Duration.ofSeconds(Math.min(BASE_BACKOFF_SECONDS << exp, MAX_BACKOFF_SECONDS));
    }
    private void scheduleBackoffLocked(UUID id, Map<String, Object> booking) {
        int nextAttempts = ((Number) booking.get("reconcile_attempts")).intValue() + 1;
        LocalDateTime nextAt = now().plus(backoffDelay(nextAttempts));
        jdbc.update("UPDATE bookings SET reconcile_attempts=?,next_reconcile_at=? WHERE id=?", nextAttempts, nextAt, id);
    }
    private void recordReconcileFailure(UUID id) {
        tx().executeWithoutResult(status -> scheduleBackoffLocked(id, lock(id)));
    }
    private void resetBackoffLocked(UUID id) {
        jdbc.update("UPDATE bookings SET reconcile_attempts=0,next_reconcile_at=NULL WHERE id=?", id);
    }
    private void reschedulePendingLocked(UUID id, LocalDateTime currentTime) {
        jdbc.update("UPDATE bookings SET reconcile_attempts=0,next_reconcile_at=? WHERE id=?",
                currentTime.plusSeconds(BASE_BACKOFF_SECONDS), id);
    }
    private boolean isReconcileCandidate(Map<String, Object> b, Attempt a, LocalDateTime currentTime) {
        boolean expiredPending = "PENDING".equals(b.get("booking_status"))
                && b.get("expired_at") != null
                && !date(b.get("expired_at")).isAfter(currentTime);
        boolean pendingPayment = "CANCEL_PENDING".equals(b.get("payment_status"))
                || "REFUND_PENDING".equals(b.get("payment_status"));
        boolean staleCreating = a != null
                && "CREATING".equals(a.state())
                && !a.updatedAt().isAfter(currentTime.minusSeconds(30));
        return expiredPending || pendingPayment || staleCreating;
    }
    private void settleAfterReconcile(UUID id) {
        tx().executeWithoutResult(status -> {
            var b = lock(id);
            LocalDateTime currentTime = now();
            if (isReconcileCandidate(b, attempt(id), currentTime)) {
                Object nextObj = b.get("next_reconcile_at");
                LocalDateTime nextAt = nextObj == null ? null : date(nextObj);
                if (nextAt == null || !nextAt.isAfter(currentTime)) {
                    reschedulePendingLocked(id, currentTime);
                }
            } else {
                resetBackoffLocked(id);
            }
        });
    }
    private Map<String,Object> lock(UUID id) {
        var rows=jdbc.queryForList("SELECT * FROM bookings WHERE id=? FOR UPDATE",id);
        if(rows.isEmpty()) throw new ResponseStatusException(NOT_FOUND,"Reservation not found");
        return rows.getFirst();
    }
    private void authorize(Map<String,Object> b) {
        if(current.getCurrentUserId()==null || (!current.isAdmin() && !current.getCurrentUserId().equals(b.get("user_id"))))
            throw new ResponseStatusException(FORBIDDEN,"Reservation belongs to another user");
    }
    private Attempt attempt(UUID booking) {
        var rows=jdbc.queryForList("SELECT * FROM payment_attempts WHERE booking_id=?",booking);
        if(rows.isEmpty()) return null;
        var p=rows.getFirst(); return new Attempt((UUID)p.get("id"),booking,(String)p.get("session_id"),(String)p.get("state"),date(p.get("checkout_expires_at")),(String)p.get("refund_id"),((Number)p.get("refund_generation")).intValue(),date(p.get("updated_at")));
    }
    public CheckoutResponse checkout(UUID id) {
        gateway.ensureConfigured();
        Attempt a=tx().execute(status -> {
            var b=lock(id);authorize(b);
            if(!"PENDING".equals(b.get("booking_status")) || !date(b.get("expired_at")).isAfter(now()))
                throw new ResponseStatusException(CONFLICT,"Reservation is not pending or has expired");
            Attempt existing=attempt(id);
            if(existing!=null) return existing;
            LocalDateTime start=jdbc.queryForObject("SELECT start_time FROM show_times WHERE id=?",LocalDateTime.class,b.get("show_time_entity_id"));
            if(start.isBefore(now().plusMinutes(35)))
                throw new ResponseStatusException(CONFLICT,"Checkout requires at least 35 minutes before showtime");
            UUID aid=UUID.randomUUID();
            var expires=now().plusMinutes(31).withNano(0);
            var updatedAt=now();
            jdbc.update("INSERT INTO payment_attempts(id,booking_id,state,updated_at,checkout_expires_at) VALUES (?,?,'CREATING',?,?)",aid,id,updatedAt,expires);
            return new Attempt(aid,id,null,"CREATING",expires,null,0,updatedAt);
        });
        var session=a.session()==null?createSession(a):gateway.retrieve(a.session());
        return new CheckoutResponse(session.id(),session.url(),LocalDateTime.ofInstant(session.expiresAt(),clock.getZone()));
    }
    private PaymentGateway.Checkout createSession(Attempt a) {
        BigDecimal total=jdbc.queryForObject("SELECT total FROM bookings WHERE id=?",BigDecimal.class,a.booking());
        PaymentGateway.Checkout session;
        try { session=gateway.create(a.id(),a.booking(),total,a.expires().atZone(clock.getZone()).toInstant()); }
        catch (PaymentGateway.CreationRejected ex) {
            tx().executeWithoutResult(status -> {
                var b=lock(a.booking());
                jdbc.update("UPDATE payment_attempts SET state='REJECTED',updated_at=? WHERE id=?",now(),a.id());
                if("PENDING".equals(b.get("booking_status"))) jdbc.update("UPDATE bookings SET booking_status='EXPIRED',payment_status='FAILED',reconcile_attempts=0,next_reconcile_at=NULL WHERE id=?",a.booking());
                else jdbc.update("UPDATE bookings SET payment_status='UNPAID',reconcile_attempts=0,next_reconcile_at=NULL WHERE id=? AND payment_status='CANCEL_PENDING'",a.booking());
                release(a.booking());
            });
            throw new ResponseStatusException(BAD_GATEWAY,"Checkout could not be created; reservation released",ex);
        }
        tx().executeWithoutResult(status -> {
            var b=lock(a.booking()); verify(session,a,b);
            jdbc.update("UPDATE payment_attempts SET session_id=?,checkout_url=?,state='READY',updated_at=?,last_error=NULL WHERE id=?",session.id(),session.url(),now(),a.id());
            if("PENDING".equals(b.get("booking_status")))
                jdbc.update("UPDATE bookings SET expired_at=?,reconcile_attempts=0,next_reconcile_at=NULL WHERE id=?",LocalDateTime.ofInstant(session.expiresAt(),clock.getZone()),a.booking());
        });
        return session;
    }
    public Booking reconcile(UUID id) {
        tx().executeWithoutResult(status -> authorize(lock(id)));
        recover(id,false);
        Booking result=bookings.findById(id).orElseThrow();
        if(result.bookingStatus()!=BookingStatus.CONFIRMED)
            throw new ResponseStatusException(CONFLICT,"Stripe has not confirmed a payment for this reservation");
        return result;
    }
    public Booking cancel(UUID id) {
        tx().executeWithoutResult(status -> {
            var b=lock(id);authorize(b);
            if("USED".equals(b.get("booking_status"))) throw new ResponseStatusException(CONFLICT,"Used reservation cannot be cancelled");
            LocalDateTime start=jdbc.queryForObject("SELECT start_time FROM show_times WHERE id=?",LocalDateTime.class,b.get("show_time_entity_id"));
            if(!start.isAfter(now())) throw new ResponseStatusException(CONFLICT,"Showtime has already started");
            if(!List.of("PENDING","CONFIRMED","CANCELLED").contains(b.get("booking_status"))) throw new ResponseStatusException(CONFLICT,"Reservation cannot be cancelled");
            Attempt existing=attempt(id);
            if(existing==null && ("PAID".equals(b.get("payment_status")) || "REFUND_PENDING".equals(b.get("payment_status")))) {
                throw new ResponseStatusException(CONFLICT,"Paid reservation without payment attempt requires manual refund");
            }
            if(!"CANCELLED".equals(b.get("booking_status")))
                jdbc.update("UPDATE bookings SET booking_status='CANCELLED',payment_status=?,reconcile_attempts=0,next_reconcile_at=NULL WHERE id=?","PAID".equals(b.get("payment_status"))?"REFUND_PENDING":"CANCEL_PENDING",id);
            if(existing==null && !"REFUNDED".equals(b.get("payment_status"))) { release(id); jdbc.update("UPDATE bookings SET payment_status='UNPAID',reconcile_attempts=0,next_reconcile_at=NULL WHERE id=?",id); }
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
        tx().executeWithoutResult(status -> {
            var b=lock(id);
            if(jdbc.queryForObject("SELECT COUNT(*) FROM payment_events WHERE event_id=?",Long.class,event.id())>0) return;
            var a=attempt(id); if(a==null) throw new ResponseStatusException(CONFLICT,"Payment attempt is not yet available");
            apply(session,a,b);
            jdbc.update("INSERT INTO payment_events(event_id,processed_at) VALUES (?,?)",event.id(),now());
        });
        // Durable REFUND_PENDING is processed by the reconciler even if this process stops here.
    }
    private void verify(PaymentGateway.Checkout s,Attempt a,Map<String,Object> b) {
        if(!a.id().toString().equals(s.attemptId()) || !a.booking().toString().equals(s.bookingId())
                || !"pen".equalsIgnoreCase(s.currency()) || ((BigDecimal)b.get("total")).movePointRight(2).longValueExact()!=s.amount()
                || (a.session()!=null && !a.session().equals(s.id())))
            throw new ResponseStatusException(CONFLICT,"Stripe payment does not match the reservation");
    }
    private void apply(PaymentGateway.Checkout s,Attempt a,Map<String,Object> b) {
        verify(s,a,b);
        jdbc.update("UPDATE payment_attempts SET session_id=?,payment_intent_id=?,updated_at=? WHERE id=?",s.id(),s.paymentIntent(),now(),a.id());
        if(s.paid()) {
            if("REFUNDED".equals(b.get("payment_status"))) {
                resetBackoffLocked(a.booking());
                return;
            }
            if(List.of("CANCELLED","EXPIRED","REFUSED").contains(b.get("booking_status"))) {
                if(!"REFUND_PENDING".equals(b.get("payment_status"))) {
                    jdbc.update("UPDATE bookings SET payment_status='REFUND_PENDING',reconcile_attempts=0,next_reconcile_at=NULL WHERE id=?",a.booking());
                }
            } else if("PENDING".equals(b.get("booking_status"))) {
                Long count=jdbc.queryForObject("SELECT COUNT(*) FROM seat_occupations WHERE booking_id=?",Long.class,a.booking());
                Long details=jdbc.queryForObject("SELECT COUNT(*) FROM booking_details WHERE booking_id=?",Long.class,a.booking());
                if(count.longValue()!=details.longValue() || count==0) {
                    jdbc.update("UPDATE bookings SET booking_status='CANCELLED',payment_status='REFUND_PENDING',reconcile_attempts=0,next_reconcile_at=NULL WHERE id=?",a.booking());
                } else jdbc.update("UPDATE bookings SET booking_status='CONFIRMED',payment_status='PAID',reconcile_attempts=0,next_reconcile_at=NULL WHERE id=?",a.booking());
            } else if(!"REFUND_PENDING".equals(b.get("payment_status")) && !"CANCEL_PENDING".equals(b.get("payment_status"))) {
                resetBackoffLocked(a.booking());
            }
        } else if("expired".equals(s.status())) {
            jdbc.update("UPDATE bookings SET booking_status=CASE WHEN booking_status='PENDING' THEN 'EXPIRED' ELSE booking_status END,payment_status=CASE WHEN payment_status='CANCEL_PENDING' THEN 'UNPAID' ELSE payment_status END,reconcile_attempts=CASE WHEN payment_status='REFUND_PENDING' THEN reconcile_attempts ELSE 0 END,next_reconcile_at=CASE WHEN payment_status='REFUND_PENDING' THEN next_reconcile_at ELSE NULL END WHERE id=?",a.booking());
            release(a.booking());
        }
    }
    private void release(UUID id) { jdbc.update("DELETE FROM seat_occupations WHERE booking_id=?",id); }
    private static LocalDateTime date(Object value) { return value instanceof LocalDateTime t?t:((Timestamp)value).toLocalDateTime(); }
    private void recover(UUID id,boolean expire) {
        Attempt a=attempt(id);
        if(a==null) {
            if(expire) tx().executeWithoutResult(status -> {
                var b=lock(id);
                if(attempt(id)==null && "PENDING".equals(b.get("booking_status")) && !date(b.get("expired_at")).isAfter(now())) {
                    jdbc.update("UPDATE bookings SET booking_status='EXPIRED',reconcile_attempts=0,next_reconcile_at=NULL WHERE id=?",id);release(id);
                } else if(!"PENDING".equals(b.get("booking_status")) && !"CANCEL_PENDING".equals(b.get("payment_status")) && !"REFUND_PENDING".equals(b.get("payment_status"))) {
                    resetBackoffLocked(id);
                }
            });
            return;
        }
        var session=a.session()==null?createSession(a):gateway.retrieve(a.session());
        String bookingStatus=jdbc.queryForObject("SELECT booking_status FROM bookings WHERE id=?",String.class,id);
        if("open".equals(session.status()) && (expire || "CANCELLED".equals(bookingStatus))) session=gateway.expire(session.id());
        final var resolved=session;
        tx().executeWithoutResult(status -> apply(resolved,attempt(id),lock(id)));
        var bookingState=jdbc.queryForMap("SELECT payment_status,next_reconcile_at FROM bookings WHERE id=?",id);
        if("REFUND_PENDING".equals(bookingState.get("payment_status")) && session.paid()) {
            Attempt latest=attempt(id);
            if(latest==null) return;
            Object nextObj=bookingState.get("next_reconcile_at");
            LocalDateTime nextAt=nextObj==null?null:date(nextObj);
            if(latest.refund()==null) {
                if(latest.generation()>=maxRefundGenerations) {
                    log.error("Automatic refund generation cap ({}) reached for reservation {}; manual intervention required",maxRefundGenerations,id);
                    if(nextAt==null || !nextAt.isAfter(now())) {
                        recordReconcileFailure(id);
                    }
                    return;
                }
                if(latest.generation()>0 && nextAt!=null && nextAt.isAfter(now())) {
                    return;
                }
            }
            var refund=gateway.refund("refund:"+latest.id()+":"+latest.generation(),session.paymentIntent(),latest.refund());
            tx().executeWithoutResult(status -> {
                var b=lock(id);
                if(!"REFUND_PENDING".equals(b.get("payment_status"))) return;
                Attempt locked=attempt(id);
                if(locked==null || locked.generation()!=latest.generation()) return;
                if("succeeded".equals(refund.status())) {
                    jdbc.update("UPDATE payment_attempts SET refund_id=?,state=?,updated_at=? WHERE id=?",refund.id(),"REFUNDED",now(),locked.id());
                    jdbc.update("UPDATE bookings SET payment_status='REFUNDED',reconcile_attempts=0,next_reconcile_at=NULL WHERE id=?",id);
                    release(id);
                } else if("failed".equals(refund.status()) || "canceled".equals(refund.status())) {
                    int nextGeneration=locked.generation()+1;
                    jdbc.update("UPDATE payment_attempts SET refund_id=NULL,refund_generation=?,state='REFUND_RETRY',updated_at=? WHERE id=?",nextGeneration,now(),locked.id());
                    scheduleBackoffLocked(id,b);
                    if(nextGeneration>=maxRefundGenerations) {
                        log.error("Automatic refund generation cap ({}) reached for reservation {}; manual intervention required",maxRefundGenerations,id);
                    }
                } else {
                    jdbc.update("UPDATE payment_attempts SET refund_id=?,state=?,updated_at=? WHERE id=?",refund.id(),"REFUNDING",now(),locked.id());
                    reschedulePendingLocked(id,now());
                }
            });
        }
    }
    @Scheduled(fixedDelayString="${app.payment-reconcile-delay:30000}")
    public void reconcilePending() {
        if(!jobsEnabled) return;
        LocalDateTime currentTime=now();
        var ids=jdbc.queryForList(
                "SELECT b.id FROM bookings b LEFT JOIN payment_attempts p ON p.booking_id=b.id "
                        + "WHERE ((b.booking_status='PENDING' AND b.expired_at<=?) "
                        + "OR b.payment_status IN ('CANCEL_PENDING','REFUND_PENDING') "
                        + "OR (p.state='CREATING' AND p.updated_at<=?)) "
                        + "AND (b.next_reconcile_at IS NULL OR b.next_reconcile_at<=?) "
                        + "ORDER BY b.next_reconcile_at NULLS FIRST, b.creat_at LIMIT 100",
                UUID.class,currentTime,currentTime.minusSeconds(30),currentTime);
        for(UUID id:ids) {
            try {
                boolean expired=Boolean.TRUE.equals(jdbc.queryForObject("SELECT expired_at<=? FROM bookings WHERE id=?",Boolean.class,now(),id));
                recover(id,expired);
                settleAfterReconcile(id);
            } catch(Exception ex) {
                recordReconcileFailure(id);
                log.warn("Payment reconciliation will retry reservation {} ({})",id,ex.getClass().getSimpleName());
            }
        }
    }
}
