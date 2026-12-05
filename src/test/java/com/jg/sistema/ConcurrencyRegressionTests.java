package com.jg.sistema;

import com.jg.sistema.auth.application.port.out.EncryptionPort;
import com.jg.sistema.auth.infrastructure.security.JwtService;
import com.jg.sistema.booking.application.service.BookingService;
import com.jg.sistema.booking.domain.exception.InvalidBookingException;
import com.jg.sistema.booking.domain.model.Booking;
import com.jg.sistema.booking.domain.model.BookingStatus;
import com.jg.sistema.booking.domain.model.PaymentStatus;
import com.jg.sistema.payments.application.PaymentService;
import com.jg.sistema.payments.application.port.PaymentGateway;
import com.jg.sistema.user.application.command.ChangePasswordCommand;
import com.jg.sistema.user.application.service.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class ConcurrencyRegressionTests {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager txManager;
    @Autowired EncryptionPort encryptionPort;
    @Autowired BookingService bookings;
    @Autowired PaymentService payments;
    @Autowired UserService users;
    @Autowired UserDetailsService details;
    @Autowired JwtService jwt;
    @MockitoBean PaymentGateway gateway;
    @MockitoBean Clock clock;

    UUID user, room, movie, show, seat, cinema;
    AtomicReference<PaymentGateway.Checkout> session = new AtomicReference<>();

    @BeforeEach
    void setup() {
        when(clock.instant()).thenReturn(Instant.parse("2026-11-01T17:00:00Z"));
        when(clock.getZone()).thenReturn(ZoneId.of("America/Lima"));
        for (String table : List.of(
                "payment_events", "payment_attempts", "seat_occupations", "booking_details", "bookings",
                "show_times", "seats", "cinema_rooms", "cinema_formats", "cinemas", "movies",
                "oauth_codes", "oauth_identities", "refresh_token", "email_verifications", "mail_outbox",
                "auth_limits", "user_roles", "users")) {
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
        jdbc.update("INSERT INTO show_times(id,movie_id,cinema_room_id,format_id,start_time,end_time) VALUES (?,?,?,100,?,?)",
                show, movie, room, LocalDateTime.now(clock).plusHours(2), LocalDateTime.now(clock).plusHours(4));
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
                    inv.getArgument(0).toString());
            session.set(s);
            return s;
        });
        when(gateway.retrieve(anyString())).thenAnswer(inv -> session.get());
    }

    void signIn() {
        var principal = details.loadUserByUsername("owner@example.test");
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
        TestSecurityContextHolder.clearContext();
    }

    Booking reserve() {
        return bookings.createBooking(show, List.of(seat));
    }

    PaymentGateway.Checkout paid() {
        var s = session.get();
        return new PaymentGateway.Checkout(
                s.id(), s.url(), s.paymentIntent(), "complete", true,
                s.amount(), s.currency(), s.expiresAt(), s.bookingId(), s.attemptId());
    }

    @Test
    void cancellingPaidBookingWithoutPaymentAttemptReturns409AndPreservesState() throws Exception {
        var b = reserve();
        jdbc.update("UPDATE bookings SET booking_status='CONFIRMED', payment_status='PAID' WHERE id=?", b.id());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM payment_attempts WHERE booking_id=?", Integer.class, b.id()));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM seat_occupations WHERE booking_id=?", Integer.class, b.id()));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> payments.cancel(b.id()));
        assertEquals(409, ex.getStatusCode().value());
        assertEquals("Paid reservation without payment attempt requires manual refund", ex.getReason());

        String token = jwt.generateToken("owner@example.test");
        mvc.perform(MockMvcRequestBuilders.put("/api/bookings/" + b.id() + "/cancel")
                        .header("Authorization", "Bearer " + token))
                .andExpect(MockMvcResultMatchers.status().isConflict())
                .andExpect(MockMvcResultMatchers.jsonPath("$.message")
                        .value("Paid reservation without payment attempt requires manual refund"));

        var row = jdbc.queryForMap("SELECT booking_status, payment_status FROM bookings WHERE id=?", b.id());
        assertEquals("CONFIRMED", row.get("booking_status"));
        assertEquals("PAID", row.get("payment_status"));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM seat_occupations WHERE booking_id=?", Integer.class, b.id()));
    }

    @Test
    void cancellingUnpaidBookingWithoutPaymentAttemptStillReleasesSeats() {
        var b = reserve();
        Booking cancelled = payments.cancel(b.id());
        assertEquals(BookingStatus.CANCELLED, cancelled.bookingStatus());
        assertEquals(PaymentStatus.UNPAID, cancelled.paymentStatus());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM seat_occupations WHERE booking_id=?", Integer.class, b.id()));
    }

    @Test
    void markAsUsedOnCancelledBookingReturns400AndKeepsCancelledState() throws Exception {
        var b = reserve();
        payments.checkout(b.id());
        session.set(paid());
        payments.reconcile(b.id());
        when(gateway.refund(anyString(), anyString(), nullable(String.class)))
                .thenReturn(new PaymentGateway.RefundResult("re_1", "pending"));
        payments.cancel(b.id());

        String token = jwt.generateToken("owner@example.test");
        mvc.perform(MockMvcRequestBuilders.put("/api/bookings/" + b.id() + "/use")
                        .header("Authorization", "Bearer " + token))
                .andExpect(MockMvcResultMatchers.status().isBadRequest());

        var row = jdbc.queryForMap("SELECT booking_status, payment_status FROM bookings WHERE id=?", b.id());
        assertEquals("CANCELLED", row.get("booking_status"));
        assertEquals("REFUND_PENDING", row.get("payment_status"));
    }

    @Test
    void concurrentCancellationIsNotOverwrittenByMarkAsUsed() throws Exception {
        var b = reserve();
        payments.checkout(b.id());
        session.set(paid());
        payments.reconcile(b.id());

        TransactionTemplate tx = new TransactionTemplate(txManager);
        CountDownLatch cancelLocked = new CountDownLatch(1);
        CountDownLatch markAsUsedStarted = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<Throwable> outcome = executor.submit((Callable<Throwable>) () -> {
                signIn();
                try {
                    assertTrue(cancelLocked.await(5, TimeUnit.SECONDS));
                    markAsUsedStarted.countDown();
                    bookings.markAsUsed(b.id());
                    return null;
                } catch (Throwable t) {
                    return t;
                } finally {
                    clear();
                }
            });

            tx.executeWithoutResult(status -> {
                jdbc.queryForList("SELECT id FROM bookings WHERE id=? FOR UPDATE", b.id());
                jdbc.update("UPDATE bookings SET booking_status='CANCELLED', payment_status='REFUND_PENDING' WHERE id=?", b.id());
                cancelLocked.countDown();
                try {
                    assertTrue(markAsUsedStarted.await(5, TimeUnit.SECONDS));
                    Thread.sleep(250);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
            });

            Throwable thrown = outcome.get(15, TimeUnit.SECONDS);
            assertInstanceOf(InvalidBookingException.class, thrown);
        }

        var row = jdbc.queryForMap("SELECT booking_status, payment_status FROM bookings WHERE id=?", b.id());
        assertEquals("CANCELLED", row.get("booking_status"));
        assertEquals("REFUND_PENDING", row.get("payment_status"));
    }

    @Test
    void deactivationIsNotUndoneByConcurrentPasswordChange() throws Exception {
        jdbc.update("UPDATE users SET password=?, is_active=TRUE, session_version=0 WHERE id=?",
                encryptionPort.encode("OldPass123!"), user);

        TransactionTemplate tx = new TransactionTemplate(txManager);
        CountDownLatch deactivatedBeforeCommit = new CountDownLatch(1);
        CountDownLatch changeStarted = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<Void> future = executor.submit(() -> {
                signIn();
                try {
                    assertTrue(deactivatedBeforeCommit.await(5, TimeUnit.SECONDS));
                    changeStarted.countDown();
                    users.changePassword(new ChangePasswordCommand("OldPass123!", "NewPass123!", "NewPass123!"));
                    return null;
                } finally {
                    clear();
                }
            });

            tx.executeWithoutResult(status -> {
                users.toggleUserStatus(user);
                deactivatedBeforeCommit.countDown();
                try {
                    assertTrue(changeStarted.await(5, TimeUnit.SECONDS));
                    Thread.sleep(350);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
            });

            future.get(15, TimeUnit.SECONDS);
        }

        var row = jdbc.queryForMap("SELECT is_active, session_version, password FROM users WHERE id=?", user);
        assertFalse((Boolean) row.get("is_active"));
        assertEquals(2L, ((Number) row.get("session_version")).longValue());
        assertTrue(encryptionPort.matches("NewPass123!", (String) row.get("password")));
    }
}
