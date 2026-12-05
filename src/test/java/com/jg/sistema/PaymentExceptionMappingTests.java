package com.jg.sistema;

import com.jg.sistema.auth.infrastructure.security.JwtService;
import com.jg.sistema.booking.application.service.BookingService;
import com.jg.sistema.booking.domain.model.Booking;
import com.jg.sistema.payments.application.port.PaymentGateway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class PaymentExceptionMappingTests {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired BookingService bookings;
    @Autowired UserDetailsService details;
    @Autowired JwtService jwt;
    @MockitoBean PaymentGateway gateway;
    @MockitoBean Clock clock;

    UUID user, room, movie, show, seat, cinema;

    @BeforeEach
    void setup() {
        when(clock.instant()).thenReturn(Instant.parse("2026-11-01T17:00:00Z"));
        when(clock.getZone()).thenReturn(ZoneId.of("America/Lima"));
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
                show, movie, room, LocalDateTime.now(clock).plusHours(2), LocalDateTime.now(clock).plusHours(4)
        );
        signIn();
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
        TestSecurityContextHolder.clearContext();
    }

    void signIn() {
        var principal = details.loadUserByUsername("owner@example.test");
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    Booking reserve() {
        return bookings.createBooking(show, List.of(seat));
    }

    @Test
    void paymentConflictMapsTo409WithIdenticalErrorResponse() throws Exception {
        Booking booking = reserve();
        jdbc.update("UPDATE bookings SET booking_status='CONFIRMED', payment_status='PAID' WHERE id=?", booking.id());
        clear();
        String token = jwt.generateToken("owner@example.test");

        mvc.perform(put("/api/bookings/" + booking.id() + "/cancel")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("Request rejected"))
                .andExpect(jsonPath("$.message").value("Paid reservation without payment attempt requires manual refund"));
    }

    @Test
    void paymentForbiddenMapsTo403WithIdenticalErrorResponse() throws Exception {
        Booking booking = reserve();
        clear();
        UUID otherId = UUID.randomUUID();
        jdbc.update("INSERT INTO users(id,email,is_active,is_verified) VALUES (?,'other@example.test',TRUE,TRUE)", otherId);
        String otherToken = jwt.generateToken("other@example.test");

        mvc.perform(put("/api/bookings/" + booking.id() + "/cancel")
                        .header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Request rejected"))
                .andExpect(jsonPath("$.message").value("Reservation belongs to another user"));
    }

    @Test
    void paymentNotFoundMapsTo404WithIdenticalErrorResponse() throws Exception {
        clear();
        String token = jwt.generateToken("owner@example.test");

        mvc.perform(post("/api/bookings/" + UUID.randomUUID() + "/checkout")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Request rejected"))
                .andExpect(jsonPath("$.message").value("Reservation not found"));
    }

    @Test
    void paymentGatewayFailureMapsTo502WithIdenticalErrorResponse() throws Exception {
        Booking booking = reserve();
        clear();
        doThrow(new PaymentGateway.CreationRejected()).when(gateway).create(any(), any(), any(), any());
        String token = jwt.generateToken("owner@example.test");

        mvc.perform(post("/api/bookings/" + booking.id() + "/checkout")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.status").value(502))
                .andExpect(jsonPath("$.error").value("Request rejected"))
                .andExpect(jsonPath("$.message").value("Checkout could not be created; reservation released"));
    }

    @Test
    void invalidPaymentRequestMapsTo400WithIdenticalErrorResponse() throws Exception {
        clear();
        when(gateway.verify("{}", "sig")).thenReturn(
                new PaymentGateway.Notification("evt_bad", "checkout.session.completed", "cs_bad")
        );
        when(gateway.retrieve("cs_bad")).thenReturn(
                new PaymentGateway.Checkout(
                        "cs_bad",
                        "https://checkout.stripe.com/test",
                        null,
                        "open",
                        false,
                        new BigDecimal("21.24").movePointRight(2).longValueExact(),
                        "pen",
                        Instant.parse("2026-11-01T18:00:00Z"),
                        "not-a-uuid",
                        "not-a-uuid"
                )
        );

        mvc.perform(post("/api/payments/stripe/webhook")
                        .header("Stripe-Signature", "sig")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Request rejected"))
                .andExpect(jsonPath("$.message").value("Missing reservation metadata"));
    }

    @Test
    void resourceNotFoundInCoordinationMapsTo404WithIdenticalErrorResponse() throws Exception {
        clear();
        String token = jwt.generateToken("owner@example.test");

        mvc.perform(post("/api/bookings")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showTimeId\":\"" + UUID.randomUUID() + "\",\"seatIds\":[\"" + seat + "\"]}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Request rejected"))
                .andExpect(jsonPath("$.message").value("Resource not found"));
    }
}
