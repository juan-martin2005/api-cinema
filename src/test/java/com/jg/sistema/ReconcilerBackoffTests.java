package com.jg.sistema;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.jg.sistema.booking.application.service.BookingService;
import com.jg.sistema.booking.domain.model.Booking;
import com.jg.sistema.booking.domain.model.BookingStatus;
import com.jg.sistema.booking.domain.model.PaymentStatus;
import com.jg.sistema.payments.application.PaymentService;
import com.jg.sistema.payments.application.port.PaymentGateway;
import com.jg.sistema.payments.infrastructure.scheduling.PaymentReconcileScheduler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class ReconcilerBackoffTests {
    private static final ZoneId ZONE = ZoneId.of("America/Lima");

    @Autowired JdbcTemplate jdbc;
    @Autowired BookingService bookings;
    @Autowired PaymentService payments;
    @Autowired PaymentReconcileScheduler paymentReconcileScheduler;
    @Autowired UserDetailsService details;
    @MockitoBean PaymentGateway gateway;
    @MockitoBean Clock clock;

    UUID user, room, movie, show, seat, cinema;
    AtomicReference<Instant> currentInstant = new AtomicReference<>();
    AtomicReference<PaymentGateway.Checkout> session = new AtomicReference<>();

    @BeforeEach
    void setup() {
        currentInstant.set(Instant.parse("2026-11-01T17:00:00Z"));
        when(clock.instant()).thenAnswer(inv -> currentInstant.get());
        when(clock.getZone()).thenReturn(ZONE);
        for (String table : List.of(
                "payment_events", "payment_attempts", "seat_occupations", "booking_details", "bookings",
                "show_times", "seats", "cinema_rooms", "cinema_formats", "cinemas", "movies",
                "oauth_codes", "oauth_identities", "refresh_token", "email_verifications",
                "mail_outbox", "auth_limits", "user_roles", "users"
        )) {
            jdbc.update("DELETE FROM " + table);
        }
        jdbc.update("DELETE FROM formats");
        user = UUID.randomUUID();
        room = UUID.randomUUID();
        movie = UUID.randomUUID();
        show = UUID.randomUUID();
        seat = UUID.randomUUID();
        cinema = UUID.randomUUID();
        jdbc.update("INSERT INTO users(id,email,is_active,is_verified) VALUES (?,'owner@example.test',TRUE,TRUE)", user);
        jdbc.update("INSERT INTO user_roles(user_id,role_id) SELECT ?,id FROM roles WHERE name='ADMIN'", user);
        jdbc.update("INSERT INTO formats(id,name,price) VALUES (100,'2D',18)");
        jdbc.update("INSERT INTO cinemas(id,name,address,city) VALUES (?,'Cinema','Address','Lima')", cinema);
        jdbc.update("INSERT INTO cinema_formats(cinema_id,format_id) VALUES (?,100)", cinema);
        jdbc.update("INSERT INTO cinema_rooms(id,name,capacity,cinema_id) VALUES (?,'Room',1,?)", room, cinema);
        jdbc.update("INSERT INTO seats(id,\"row\",number,pos_x,pos_y,room_id) VALUES (?,'A',1,0,0,?)", seat, room);
        jdbc.update("INSERT INTO movies(id,title,duration) VALUES (?,'Film',120)", movie);
        jdbc.update(
                "INSERT INTO show_times(id,movie_id,cinema_room_id,format_id,start_time,end_time) VALUES (?,?,?,100,?,?)",
                show, movie, room, now().plusHours(2), now().plusHours(4)
        );
        signIn();
        when(gateway.create(any(), any(), any(), any())).thenAnswer(inv -> {
            var s = new PaymentGateway.Checkout(
                    "cs_test_" + inv.getArgument(0),
                    "https://checkout.stripe.com/test",
                    "pi_test",
                    "open",
                    false,
                    ((BigDecimal) inv.getArgument(2)).movePointRight(2).longValueExact(),
                    "pen",
                    inv.getArgument(3),
                    inv.getArgument(1).toString(),
                    inv.getArgument(0).toString()
            );
            session.set(s);
            return s;
        });
        when(gateway.retrieve(anyString())).thenAnswer(inv -> session.get());
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
        TestSecurityContextHolder.clearContext();
    }

    void signIn() {
        var principal = details.loadUserByUsername("owner@example.test");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities())
        );
    }

    LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    void advanceSeconds(long seconds) {
        currentInstant.updateAndGet(instant -> instant.plusSeconds(seconds));
    }

    void runReconcileCycle() {
        ReflectionTestUtils.setField(paymentReconcileScheduler, "jobsEnabled", true);
        try {
            paymentReconcileScheduler.reconcilePending();
        } finally {
            ReflectionTestUtils.setField(paymentReconcileScheduler, "jobsEnabled", false);
        }
    }

    Booking reserve() {
        return bookings.createBooking(show, List.of(seat));
    }

    PaymentGateway.Checkout paid() {
        var s = session.get();
        return new PaymentGateway.Checkout(
                s.id(), s.url(), s.paymentIntent(), "complete", true,
                s.amount(), s.currency(), s.expiresAt(), s.bookingId(), s.attemptId()
        );
    }

    @Test
    void failingBatchDoesNotStarveNewerCandidates() {
        List<UUID> bookingIds = new ArrayList<>(101);
        List<UUID> attemptIds = new ArrayList<>(101);
        LocalDateTime baseCreated = now().minusMinutes(200);
        LocalDateTime expiredAt = now().minusMinutes(5);

        for (int i = 1; i <= 101; i++) {
            UUID seatId = i == 1 ? seat : UUID.randomUUID();
            if (i > 1) {
                jdbc.update(
                        "INSERT INTO seats(id,\"row\",number,pos_x,pos_y,room_id) VALUES (?,'A',?,?,0,?)",
                        seatId, i, i - 1, room
                );
            }
            UUID bookingId = UUID.randomUUID();
            UUID attemptId = UUID.randomUUID();
            bookingIds.add(bookingId);
            attemptIds.add(attemptId);
            jdbc.update(
                    "INSERT INTO bookings(id,code,booking_status,payment_status,sub_total,tax,total,creat_at,expired_at,show_time_entity_id,user_id) "
                            + "VALUES (?,?,'PENDING','UNPAID',18.00,3.24,21.24,?,?,?,?)",
                    bookingId, "BKG-BATCH-" + i, baseCreated.plusMinutes(i), expiredAt, show, user
            );
            jdbc.update(
                    "INSERT INTO booking_details(id,seat_label,ticket_type,price,booking_id) VALUES (?,?,'2D',18.00,?)",
                    UUID.randomUUID(), "A" + i, bookingId
            );
            jdbc.update(
                    "INSERT INTO seat_occupations(show_time_id,seat_id,booking_id) VALUES (?,?,?)",
                    show, seatId, bookingId
            );
            jdbc.update(
                    "INSERT INTO payment_attempts(id,booking_id,session_id,state,checkout_expires_at,updated_at) VALUES (?,?,?,'READY',?,?)",
                    attemptId, bookingId, "cs_batch_" + i, expiredAt, baseCreated.plusMinutes(i)
            );
        }

        UUID booking101 = bookingIds.get(100);
        UUID attempt101 = attemptIds.get(100);
        Instant expiresInstant = expiredAt.atZone(ZONE).toInstant();
        var open101 = new PaymentGateway.Checkout(
                "cs_batch_101", "https://checkout.stripe.com/test", "pi_batch_101", "open", false,
                2124L, "pen", expiresInstant, booking101.toString(), attempt101.toString()
        );
        var expired101 = new PaymentGateway.Checkout(
                "cs_batch_101", "https://checkout.stripe.com/test", null, "expired", false,
                2124L, "pen", expiresInstant, booking101.toString(), attempt101.toString()
        );

        when(gateway.retrieve(anyString())).thenAnswer(inv -> {
            String sid = inv.getArgument(0);
            if ("cs_batch_101".equals(sid)) {
                return open101;
            }
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Stripe unreachable");
        });
        when(gateway.expire("cs_batch_101")).thenReturn(expired101);

        runReconcileCycle();

        assertEquals(BookingStatus.PENDING, bookings.getBookingById(booking101).bookingStatus());
        assertEquals(100, jdbc.queryForObject(
                "SELECT COUNT(*) FROM bookings WHERE booking_status='PENDING' AND reconcile_attempts=1 AND next_reconcile_at=?",
                Integer.class, now().plusSeconds(60)
        ));
        assertEquals(101, jdbc.queryForObject("SELECT COUNT(*) FROM seat_occupations", Integer.class));

        advanceSeconds(30);
        runReconcileCycle();

        assertEquals(BookingStatus.EXPIRED, bookings.getBookingById(booking101).bookingStatus());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM seat_occupations WHERE booking_id=?", Integer.class, booking101));
        assertEquals(0, jdbc.queryForObject("SELECT reconcile_attempts FROM bookings WHERE id=?", Integer.class, booking101));
        assertNull(jdbc.queryForObject("SELECT next_reconcile_at FROM bookings WHERE id=?", LocalDateTime.class, booking101));
        assertEquals(100, jdbc.queryForObject("SELECT COUNT(*) FROM seat_occupations", Integer.class));
        assertEquals(100, jdbc.queryForObject(
                "SELECT COUNT(*) FROM bookings WHERE booking_status='PENDING'",
                Integer.class
        ));
    }

    @Test
    void failureAppliesExponentialBackoffAndSuccessResetsIt() {
        Booking booking = reserve();
        payments.checkout(booking.id());
        jdbc.update("UPDATE bookings SET expired_at=? WHERE id=?", now().minusMinutes(1), booking.id());

        when(gateway.retrieve(anyString())).thenThrow(new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Stripe down"));

        long[] expectedDelays = {60, 120, 240, 480, 960, 1920, 3600, 3600};

        runReconcileCycle();
        assertEquals(1, jdbc.queryForObject("SELECT reconcile_attempts FROM bookings WHERE id=?", Integer.class, booking.id()));
        assertEquals(now().plusSeconds(expectedDelays[0]),
                jdbc.queryForObject("SELECT next_reconcile_at FROM bookings WHERE id=?", LocalDateTime.class, booking.id()));

        advanceSeconds(59);
        runReconcileCycle();
        verify(gateway, times(1)).retrieve(anyString());
        assertEquals(1, jdbc.queryForObject("SELECT reconcile_attempts FROM bookings WHERE id=?", Integer.class, booking.id()));

        advanceSeconds(1);
        for (int i = 1; i < expectedDelays.length; i++) {
            runReconcileCycle();
            int expectedAttempts = i + 1;
            assertEquals(expectedAttempts, jdbc.queryForObject("SELECT reconcile_attempts FROM bookings WHERE id=?", Integer.class, booking.id()));
            assertEquals(now().plusSeconds(expectedDelays[i]),
                    jdbc.queryForObject("SELECT next_reconcile_at FROM bookings WHERE id=?", LocalDateTime.class, booking.id()));
            assertEquals(BookingStatus.PENDING, bookings.getBookingById(booking.id()).bookingStatus());
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM seat_occupations WHERE booking_id=?", Integer.class, booking.id()));
            advanceSeconds(expectedDelays[i]);
        }

        PaymentGateway.Checkout openSession = session.get();
        PaymentGateway.Checkout expiredSession = new PaymentGateway.Checkout(
                openSession.id(), openSession.url(), null, "expired", false,
                openSession.amount(), openSession.currency(), openSession.expiresAt(),
                openSession.bookingId(), openSession.attemptId()
        );
        doReturn(openSession).when(gateway).retrieve(openSession.id());
        doReturn(expiredSession).when(gateway).expire(openSession.id());

        runReconcileCycle();

        assertEquals(BookingStatus.EXPIRED, bookings.getBookingById(booking.id()).bookingStatus());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM seat_occupations WHERE booking_id=?", Integer.class, booking.id()));
        assertEquals(0, jdbc.queryForObject("SELECT reconcile_attempts FROM bookings WHERE id=?", Integer.class, booking.id()));
        assertNull(jdbc.queryForObject("SELECT next_reconcile_at FROM bookings WHERE id=?", LocalDateTime.class, booking.id()));
        assertNotNull(bookings.getBookingById(booking.id()));
    }

    @Test
    void failedRefundRespectsBackoffAndStopsAtMaxGenerations() {
        Logger paymentLogger = (Logger) LoggerFactory.getLogger(PaymentService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        paymentLogger.addAppender(appender);
        try {
            jdbc.update("UPDATE show_times SET start_time=?, end_time=? WHERE id=?", now().plusHours(10), now().plusHours(12), show);
            Booking booking = reserve();
            payments.checkout(booking.id());
            session.set(paid());
            payments.reconcile(booking.id());
            UUID attemptId = jdbc.queryForObject("SELECT id FROM payment_attempts WHERE booking_id=?", UUID.class, booking.id());

            AtomicInteger calls = new AtomicInteger();
            when(gateway.refund(anyString(), eq("pi_test"), isNull())).thenAnswer(inv -> {
                int n = calls.incrementAndGet();
                return new PaymentGateway.RefundResult("re_fail_" + n, n % 2 == 1 ? "failed" : "canceled");
            });

            payments.cancel(booking.id());
            assertEquals(1, calls.get());
            assertEquals(PaymentStatus.REFUND_PENDING, bookings.getBookingById(booking.id()).paymentStatus());
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM seat_occupations WHERE booking_id=?", Integer.class, booking.id()));
            assertNull(jdbc.queryForObject("SELECT refund_id FROM payment_attempts WHERE booking_id=?", String.class, booking.id()));
            assertEquals(1, jdbc.queryForObject("SELECT refund_generation FROM payment_attempts WHERE booking_id=?", Integer.class, booking.id()));
            assertEquals(1, jdbc.queryForObject("SELECT reconcile_attempts FROM bookings WHERE id=?", Integer.class, booking.id()));
            assertEquals(now().plusSeconds(60),
                    jdbc.queryForObject("SELECT next_reconcile_at FROM bookings WHERE id=?", LocalDateTime.class, booking.id()));

            advanceSeconds(30);
            runReconcileCycle();
            payments.cancel(booking.id());
            assertEquals(1, calls.get());
            assertEquals(1, jdbc.queryForObject("SELECT refund_generation FROM payment_attempts WHERE booking_id=?", Integer.class, booking.id()));
            assertEquals(PaymentStatus.REFUND_PENDING, bookings.getBookingById(booking.id()).paymentStatus());

            for (int gen = 1; gen < 5; gen++) {
                LocalDateTime nextAt = jdbc.queryForObject("SELECT next_reconcile_at FROM bookings WHERE id=?", LocalDateTime.class, booking.id());
                assertNotNull(nextAt);
                assertTrue(nextAt.isAfter(now()));
                currentInstant.set(nextAt.atZone(ZONE).toInstant());
                runReconcileCycle();
                assertEquals(gen + 1, calls.get());
                assertEquals(gen + 1, jdbc.queryForObject("SELECT refund_generation FROM payment_attempts WHERE booking_id=?", Integer.class, booking.id()));
                assertEquals(PaymentStatus.REFUND_PENDING, bookings.getBookingById(booking.id()).paymentStatus());
                assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM seat_occupations WHERE booking_id=?", Integer.class, booking.id()));
            }

            advanceSeconds(7200);
            runReconcileCycle();
            advanceSeconds(7200);
            runReconcileCycle();
            payments.cancel(booking.id());

            ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);
            verify(gateway, times(5)).refund(keys.capture(), eq("pi_test"), isNull());
            assertEquals(List.of(
                    "refund:" + attemptId + ":0",
                    "refund:" + attemptId + ":1",
                    "refund:" + attemptId + ":2",
                    "refund:" + attemptId + ":3",
                    "refund:" + attemptId + ":4"
            ), keys.getAllValues());
            assertEquals(5, jdbc.queryForObject("SELECT refund_generation FROM payment_attempts WHERE booking_id=?", Integer.class, booking.id()));
            assertEquals(PaymentStatus.REFUND_PENDING, bookings.getBookingById(booking.id()).paymentStatus());
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM seat_occupations WHERE booking_id=?", Integer.class, booking.id()));

            List<ILoggingEvent> errorEvents = appender.list.stream()
                    .filter(e -> e.getLevel() == Level.ERROR)
                    .toList();
            assertFalse(errorEvents.isEmpty());
            assertTrue(errorEvents.stream().anyMatch(e -> e.getFormattedMessage().contains(booking.id().toString())));
            assertTrue(errorEvents.stream().noneMatch(e ->
                    e.getFormattedMessage().contains("sk_test") || e.getFormattedMessage().contains("pi_test")));
        } finally {
            paymentLogger.detachAppender(appender);
        }
    }

    @Test
    void maxRefundGenerationsCapIsConfigurable() {
        ReflectionTestUtils.setField(payments, "maxRefundGenerations", 2);
        try {
            jdbc.update("UPDATE show_times SET start_time=?, end_time=? WHERE id=?", now().plusHours(10), now().plusHours(12), show);
            Booking booking = reserve();
            payments.checkout(booking.id());
            session.set(paid());
            payments.reconcile(booking.id());
            UUID attemptId = jdbc.queryForObject("SELECT id FROM payment_attempts WHERE booking_id=?", UUID.class, booking.id());

            AtomicInteger calls = new AtomicInteger();
            when(gateway.refund(anyString(), eq("pi_test"), isNull())).thenAnswer(inv -> {
                int n = calls.incrementAndGet();
                return new PaymentGateway.RefundResult("re_cap_" + n, "failed");
            });

            payments.cancel(booking.id());
            LocalDateTime nextAt = jdbc.queryForObject("SELECT next_reconcile_at FROM bookings WHERE id=?", LocalDateTime.class, booking.id());
            assertNotNull(nextAt);
            currentInstant.set(nextAt.atZone(ZONE).toInstant());
            runReconcileCycle();

            advanceSeconds(7200);
            runReconcileCycle();

            ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);
            verify(gateway, times(2)).refund(keys.capture(), eq("pi_test"), isNull());
            assertEquals(List.of("refund:" + attemptId + ":0", "refund:" + attemptId + ":1"), keys.getAllValues());
            assertEquals(2, jdbc.queryForObject("SELECT refund_generation FROM payment_attempts WHERE booking_id=?", Integer.class, booking.id()));
            assertEquals(PaymentStatus.REFUND_PENDING, bookings.getBookingById(booking.id()).paymentStatus());
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM seat_occupations WHERE booking_id=?", Integer.class, booking.id()));
        } finally {
            ReflectionTestUtils.setField(payments, "maxRefundGenerations", 5);
        }
    }

    @Test
    void pendingRefundBatchDoesNotStarveNewerCandidates() {
        LocalDateTime baseCreated = now().minusMinutes(200);
        LocalDateTime checkoutExpires = now().plusMinutes(10);
        Instant expiresInstant = checkoutExpires.atZone(ZONE).toInstant();
        Map<String, PaymentGateway.Checkout> sessionsById = new HashMap<>();
        List<UUID> bookingIds = new ArrayList<>(101);

        for (int i = 1; i <= 101; i++) {
            UUID seatId = i == 1 ? seat : UUID.randomUUID();
            if (i > 1) {
                jdbc.update(
                        "INSERT INTO seats(id,\"row\",number,pos_x,pos_y,room_id) VALUES (?,'A',?,?,0,?)",
                        seatId, i, i - 1, room
                );
            }
            UUID bookingId = UUID.randomUUID();
            UUID attemptId = UUID.randomUUID();
            bookingIds.add(bookingId);
            String sessionId = "cs_pending_" + i;
            String paymentIntentId = "pi_pending_" + i;

            jdbc.update(
                    "INSERT INTO bookings(id,code,booking_status,payment_status,sub_total,tax,total,creat_at,expired_at,show_time_entity_id,user_id) "
                            + "VALUES (?,?,'CANCELLED','REFUND_PENDING',18.00,3.24,21.24,?,?,?,?)",
                    bookingId, "BKG-PEND-" + i, baseCreated.plusMinutes(i), checkoutExpires, show, user
            );
            jdbc.update(
                    "INSERT INTO booking_details(id,seat_label,ticket_type,price,booking_id) VALUES (?,?,'2D',18.00,?)",
                    UUID.randomUUID(), "A" + i, bookingId
            );
            jdbc.update(
                    "INSERT INTO seat_occupations(show_time_id,seat_id,booking_id) VALUES (?,?,?)",
                    show, seatId, bookingId
            );
            jdbc.update(
                    "INSERT INTO payment_attempts(id,booking_id,session_id,payment_intent_id,state,checkout_expires_at,updated_at) "
                            + "VALUES (?,?,?,?,'READY',?,?)",
                    attemptId, bookingId, sessionId, paymentIntentId, checkoutExpires, baseCreated.plusMinutes(i)
            );
            sessionsById.put(sessionId, new PaymentGateway.Checkout(
                    sessionId, "https://checkout.stripe.com/test", paymentIntentId, "complete", true,
                    2124L, "pen", expiresInstant, bookingId.toString(), attemptId.toString()
            ));
        }

        UUID booking101 = bookingIds.get(100);
        when(gateway.retrieve(anyString())).thenAnswer(inv -> sessionsById.get((String) inv.getArgument(0)));
        when(gateway.refund(anyString(), anyString(), nullable(String.class))).thenAnswer(inv -> {
            String intent = inv.getArgument(1);
            if ("pi_pending_101".equals(intent)) {
                return new PaymentGateway.RefundResult("re_ok_101", "succeeded");
            }
            return new PaymentGateway.RefundResult("re_pending_" + intent, "pending");
        });

        runReconcileCycle();

        assertEquals(PaymentStatus.REFUND_PENDING, bookings.getBookingById(booking101).paymentStatus());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM seat_occupations WHERE booking_id=?", Integer.class, booking101));
        assertNull(jdbc.queryForObject("SELECT next_reconcile_at FROM bookings WHERE id=?", LocalDateTime.class, booking101));
        assertEquals(100, jdbc.queryForObject(
                "SELECT COUNT(*) FROM bookings WHERE payment_status='REFUND_PENDING' AND reconcile_attempts=0 AND next_reconcile_at=?",
                Integer.class, now().plusSeconds(30)
        ));
        assertEquals(101, jdbc.queryForObject("SELECT COUNT(*) FROM seat_occupations", Integer.class));

        advanceSeconds(30);
        runReconcileCycle();

        assertEquals(PaymentStatus.REFUNDED, bookings.getBookingById(booking101).paymentStatus());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM seat_occupations WHERE booking_id=?", Integer.class, booking101));
        assertEquals(0, jdbc.queryForObject("SELECT reconcile_attempts FROM bookings WHERE id=?", Integer.class, booking101));
        assertNull(jdbc.queryForObject("SELECT next_reconcile_at FROM bookings WHERE id=?", LocalDateTime.class, booking101));
        assertEquals(100, jdbc.queryForObject(
                "SELECT COUNT(*) FROM bookings WHERE payment_status='REFUND_PENDING' AND reconcile_attempts=0",
                Integer.class
        ));
        assertEquals(100, jdbc.queryForObject("SELECT COUNT(*) FROM seat_occupations", Integer.class));
    }
}
