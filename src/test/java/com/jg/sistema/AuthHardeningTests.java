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
import org.springframework.test.util.ReflectionTestUtils;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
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

    @Test
    void resendCodeReturnsUniformResponseWithoutEnumeratingAccounts() throws Exception {
        UUID unverifiedId = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO users(id,email,is_active,is_verified) VALUES (?,'unverified@example.test',FALSE,FALSE)",
                unverifiedId
        );

        String missingBody = mvc.perform(post("/api/email/resend-code").param("email", "missing@example.test"))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        String verifiedBody = mvc.perform(post("/api/email/resend-code").param("email", "owner@example.test"))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        String unverifiedBody = mvc.perform(post("/api/email/resend-code").param("email", "unverified@example.test"))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();

        assertEquals(missingBody, verifiedBody);
        assertEquals(verifiedBody, unverifiedBody);

        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM mail_outbox", Integer.class));
        assertEquals("unverified@example.test", jdbc.queryForObject("SELECT recipient FROM mail_outbox", String.class));

        mvc.perform(post("/api/email/resend-code").param("email", "missing@example.test"))
                .andExpect(status().isTooManyRequests());
        mvc.perform(post("/api/email/resend-code").param("email", "owner@example.test"))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void expiredVerificationCodeReturnsSameErrorForCorrectAndWrongCode() throws Exception {
        UUID unverifiedId = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO users(id,email,is_active,is_verified) VALUES (?,'expired@example.test',FALSE,FALSE)",
                unverifiedId
        );

        emailService.sendCodeToEmail("expired@example.test");
        String mailBody = jdbc.queryForObject(
                "SELECT body FROM mail_outbox WHERE recipient='expired@example.test'",
                String.class
        );
        Matcher matcher = Pattern.compile("(\\d{6})").matcher(mailBody);
        assertTrue(matcher.find());
        String correctCode = matcher.group(1);
        String wrongCode = correctCode.equals("000000") ? "999999" : "000000";

        jdbc.update(
                "UPDATE email_verifications SET expires_at=? WHERE email='expired@example.test'",
                LocalDateTime.now(clock).minusMinutes(1)
        );

        String correctErrorBody = mvc.perform(post("/api/email/verify-email")
                        .param("email", "expired@example.test")
                        .param("code", correctCode))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();

        String wrongErrorBody = mvc.perform(post("/api/email/verify-email")
                        .param("email", "expired@example.test")
                        .param("code", wrongCode))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();

        assertEquals(correctErrorBody, wrongErrorBody);
        assertTrue(correctErrorBody.contains("The verification code has expired."));
        assertFalse(Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT is_verified FROM users WHERE id=?",
                Boolean.class,
                unverifiedId
        )));
    }

    @Test
    void otpIsStoredAsHmacAndVerifiesWithCorrectCode() throws Exception {
        UUID firstUserId = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO users(id,email,is_active,is_verified) VALUES (?,'otp-hmac@example.test',FALSE,FALSE)",
                firstUserId
        );

        emailService.sendCodeToEmail("otp-hmac@example.test");
        String mailBody = jdbc.queryForObject(
                "SELECT body FROM mail_outbox WHERE recipient='otp-hmac@example.test'",
                String.class
        );
        Matcher matcher = Pattern.compile("(\\d{6})").matcher(mailBody);
        assertTrue(matcher.find());
        String code = matcher.group(1);

        String storedCode = jdbc.queryForObject(
                "SELECT code FROM email_verifications WHERE email='otp-hmac@example.test'",
                String.class
        );
        assertNotEquals(code, storedCode);
        assertFalse(storedCode.contains(code));
        assertTrue(storedCode.matches("^[0-9a-f]{64}$"));

        String wrongCode = code.equals("000000") ? "999999" : "000000";
        mvc.perform(post("/api/email/verify-email")
                        .param("email", "otp-hmac@example.test")
                        .param("code", wrongCode))
                .andExpect(status().isBadRequest());

        mvc.perform(post("/api/email/verify-email")
                        .param("email", "otp-hmac@example.test")
                        .param("code", code))
                .andExpect(status().isOk());

        assertTrue(Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT is_verified FROM users WHERE id=?",
                Boolean.class,
                firstUserId
        )));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM email_verifications WHERE email='otp-hmac@example.test'",
                Integer.class
        ));

        UUID secondUserId = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO users(id,email,is_active,is_verified) VALUES (?,'otp-secret@example.test',FALSE,FALSE)",
                secondUserId
        );
        emailService.sendCodeToEmail("otp-secret@example.test");
        String fallbackMail = jdbc.queryForObject(
                "SELECT body FROM mail_outbox WHERE recipient='otp-secret@example.test'",
                String.class
        );
        Matcher fallbackMatcher = Pattern.compile("(\\d{6})").matcher(fallbackMail);
        assertTrue(fallbackMatcher.find());
        String fallbackCode = fallbackMatcher.group(1);
        String fallbackHash = jdbc.queryForObject(
                "SELECT code FROM email_verifications WHERE email='otp-secret@example.test'",
                String.class
        );

        try {
            ReflectionTestUtils.setField(emailService, "otpSecret", "custom-otp-secret-for-test");
            mvc.perform(post("/api/email/verify-email")
                            .param("email", "otp-secret@example.test")
                            .param("code", fallbackCode))
                    .andExpect(status().isBadRequest());

            jdbc.update("DELETE FROM mail_outbox WHERE recipient='otp-secret@example.test'");
            when(clock.instant()).thenReturn(Instant.parse("2026-11-01T17:02:00Z"));
            emailService.sendCodeToEmail("otp-secret@example.test");
            String customMail = jdbc.queryForObject(
                    "SELECT body FROM mail_outbox WHERE recipient='otp-secret@example.test'",
                    String.class
            );
            Matcher customMatcher = Pattern.compile("(\\d{6})").matcher(customMail);
            assertTrue(customMatcher.find());
            String customCode = customMatcher.group(1);
            String customHash = jdbc.queryForObject(
                    "SELECT code FROM email_verifications WHERE email='otp-secret@example.test'",
                    String.class
            );
            assertTrue(customHash.matches("^[0-9a-f]{64}$"));
            assertNotEquals(fallbackHash, customHash);

            mvc.perform(post("/api/email/verify-email")
                            .param("email", "otp-secret@example.test")
                            .param("code", customCode))
                    .andExpect(status().isOk());
        } finally {
            ReflectionTestUtils.setField(emailService, "otpSecret", "");
        }
    }

    @Test
    void exhaustedOutboxBodyOlderThan24HoursIsClearedByCleanup() {
        UUID oldExhausted = UUID.randomUUID();
        UUID recentExhausted = UUID.randomUUID();
        UUID oldRetrying = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now(clock);

        jdbc.update(
                "INSERT INTO mail_outbox(id,recipient,subject,body,attempts,next_attempt,sent) VALUES (?,?,?,?,?,?,FALSE)",
                oldExhausted, "a@example.test", "VERIFICATION CODE", "Your verification code is: 111111", 5, now.minusHours(25)
        );
        jdbc.update(
                "INSERT INTO mail_outbox(id,recipient,subject,body,attempts,next_attempt,sent) VALUES (?,?,?,?,?,?,FALSE)",
                recentExhausted, "b@example.test", "VERIFICATION CODE", "Your verification code is: 222222", 5, now.minusHours(12)
        );
        jdbc.update(
                "INSERT INTO mail_outbox(id,recipient,subject,body,attempts,next_attempt,sent) VALUES (?,?,?,?,?,?,FALSE)",
                oldRetrying, "c@example.test", "VERIFICATION CODE", "Your verification code is: 333333", 4, now.minusHours(25)
        );

        ReflectionTestUtils.setField(authRateLimiter, "jobsEnabled", true);
        try {
            authRateLimiter.cleanup();
        } finally {
            ReflectionTestUtils.setField(authRateLimiter, "jobsEnabled", false);
        }

        assertEquals("", jdbc.queryForObject("SELECT body FROM mail_outbox WHERE id=?", String.class, oldExhausted));
        assertEquals(
                "Your verification code is: 222222",
                jdbc.queryForObject("SELECT body FROM mail_outbox WHERE id=?", String.class, recentExhausted)
        );
        assertEquals(
                "Your verification code is: 333333",
                jdbc.queryForObject("SELECT body FROM mail_outbox WHERE id=?", String.class, oldRetrying)
        );
    }
}
