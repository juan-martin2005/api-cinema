package com.jg.sistema;

import com.jg.sistema.auth.application.service.AuthRateLimiter;
import com.jg.sistema.auth.application.service.EmailService;
import com.jg.sistema.auth.application.service.RefreshTokenService;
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

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class AuthHardeningTests {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserDetailsService details;
    @Autowired RefreshTokenService refreshTokenService;
    @Autowired EmailService emailService;
    @Autowired AuthRateLimiter authRateLimiter;

    @MockitoBean PaymentGateway gateway;
    @MockitoBean Clock clock;

    UUID user;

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
        jdbc.update("INSERT INTO users(id,email,is_active,is_verified) VALUES (?,'owner@example.test',TRUE,TRUE)", user);
        jdbc.update("INSERT INTO user_roles(user_id,role_id) SELECT ?,id FROM roles WHERE name='ADMIN'", user);

        var principal = details.loadUserByUsername("owner@example.test");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities())
        );
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
        TestSecurityContextHolder.clearContext();
    }

    @Test
    void expiredRefreshTokenRevokesOnlyThatSession() throws Exception {
        String sessionA = refreshTokenService.createRefreshToken(user);
        String sessionB = refreshTokenService.createRefreshToken(user);

        jdbc.update(
                "UPDATE refresh_token SET expiry_date=? WHERE token=?",
                OffsetDateTime.ofInstant(clock.instant().minus(Duration.ofDays(1)), ZoneOffset.UTC),
                AuthRateLimiter.digest(sessionA)
        );

        mvc.perform(post("/api/auth/refreshToken")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + sessionA + "\"}"))
                .andExpect(status().isUnauthorized());

        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM refresh_token WHERE user_id=?", Integer.class, user));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM refresh_token WHERE token=?",
                Integer.class,
                AuthRateLimiter.digest(sessionB)
        ));

        mvc.perform(post("/api/auth/refreshToken")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + sessionB + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").value(not(sessionB)));
    }
}
