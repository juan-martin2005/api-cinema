package com.jg.sistema;

import com.jg.sistema.auth.application.port.out.EncryptionPort;
import com.jg.sistema.auth.application.service.AuthRateLimiter;
import com.jg.sistema.auth.infrastructure.security.JwtService;
import com.jg.sistema.payments.application.port.PaymentGateway;
import com.jg.sistema.user.application.service.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class PasswordSetupTests {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserService userService;
    @Autowired JwtService jwt;
    @Autowired EncryptionPort encryptionPort;
    @Autowired AuthRateLimiter authRateLimiter;
    @Autowired ObjectMapper objectMapper;

    @MockitoBean PaymentGateway gateway;
    @MockitoBean Clock clock;

    private static final Instant BASE_INSTANT = Instant.parse("2026-11-01T17:00:00Z");

    @BeforeEach
    void setup() {
        when(clock.instant()).thenReturn(BASE_INSTANT);
        when(clock.getZone()).thenReturn(ZoneId.of("America/Lima"));
        cleanDatabase();
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
        TestSecurityContextHolder.clearContext();
        cleanDatabase();
    }

    private void cleanDatabase() {
        for (String table : List.of(
                "payment_events", "payment_attempts", "seat_occupations", "booking_details", "bookings",
                "show_times", "seats", "cinema_rooms", "cinema_formats", "cinemas", "movies",
                "password_setup_codes", "oauth_codes", "oauth_identities", "refresh_token",
                "email_verifications", "mail_outbox", "auth_limits", "user_roles", "users"
        )) {
            jdbc.update("DELETE FROM " + table);
        }
        jdbc.update("DELETE FROM formats");
    }

    private UUID createOAuthUser(String email) {
        userService.registerUserOauth2(email, "OAuth", "User");
        return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", UUID.class, email);
    }

    private UUID createPasswordUser(String email, String rawPassword) {
        UUID id = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO users(id, name, last_name, email, password, is_active, is_verified) VALUES (?, 'Local', 'User', ?, ?, TRUE, TRUE)",
                id, email, encryptionPort.encode(rawPassword)
        );
        jdbc.update("INSERT INTO user_roles(user_id, role_id) SELECT ?, id FROM roles WHERE name = 'USER'", id);
        return id;
    }

    private String requestCodeAndExtractFromOutbox(String email, String bearerToken) throws Exception {
        mvc.perform(post("/api/user/me/password/setup-code")
                        .header("Authorization", "Bearer " + bearerToken))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.success").value(true));

        String mailBody = jdbc.queryForObject(
                "SELECT body FROM mail_outbox WHERE recipient = ?",
                String.class,
                email
        );
        assertNotNull(mailBody);
        Matcher matcher = Pattern.compile("(\\d{6})").matcher(mailBody);
        assertTrue(matcher.find(), "Expected 6-digit code in mail body: " + mailBody);
        return matcher.group(1);
    }

    @Test
    void fullPasswordSetupFlowHashesCodeRevokesTokensAndAllowsPasswordLogin() throws Exception {
        String email = "oauth-flow@example.test";
        UUID userId = createOAuthUser(email);
        assertNull(jdbc.queryForObject("SELECT password FROM users WHERE id = ?", String.class, userId));
        long initialSessionVersion = jdbc.queryForObject(
                "SELECT session_version FROM users WHERE id = ?", Long.class, userId);

        String oldToken = jwt.generateToken(email);
        String code = requestCodeAndExtractFromOutbox(email, oldToken);

        String storedHash = jdbc.queryForObject(
                "SELECT code_hash FROM password_setup_codes WHERE user_id = ?",
                String.class,
                userId
        );
        assertNotNull(storedHash);
        assertNotEquals(code, storedHash);
        assertFalse(storedHash.contains(code));
        assertTrue(storedHash.matches("^[0-9a-f]{64}$"));

        mvc.perform(post("/api/user/me/password")
                        .header("Authorization", "Bearer " + oldToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "%s",
                                  "newPassword": "NewSecurePassword1!",
                                  "confirmNewPassword": "NewSecurePassword1!"
                                }
                                """.formatted(code)))
                .andExpect(status().isNoContent());

        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM password_setup_codes WHERE user_id = ?", Integer.class, userId));

        long updatedSessionVersion = jdbc.queryForObject(
                "SELECT session_version FROM users WHERE id = ?", Long.class, userId);
        assertEquals(initialSessionVersion + 1, updatedSessionVersion);

        // Old access token must be rejected after session_version bump.
        mvc.perform(get("/api/user/me")
                        .header("Authorization", "Bearer " + oldToken))
                .andExpect(status().isUnauthorized());

        // Login with email + newly set password succeeds.
        mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "password": "NewSecurePassword1!"
                                }
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty());
    }

    @Test
    void wrongCodeAndExpiredCodeReturnSame400Message() throws Exception {
        String email = "oauth-expired@example.test";
        createOAuthUser(email);
        String token = jwt.generateToken(email);
        String realCode = requestCodeAndExtractFromOutbox(email, token);
        String wrongCode = realCode.equals("000000") ? "999999" : "000000";

        String wrongBody = mvc.perform(post("/api/user/me/password")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "%s",
                                  "newPassword": "NewSecurePassword1!",
                                  "confirmNewPassword": "NewSecurePassword1!"
                                }
                                """.formatted(wrongCode)))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();

        // Advance clock past the 10-minute code TTL while keeping the 15-minute JWT valid.
        when(clock.instant()).thenReturn(BASE_INSTANT.plusSeconds(11 * 60));

        String expiredBody = mvc.perform(post("/api/user/me/password")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "%s",
                                  "newPassword": "NewSecurePassword1!",
                                  "confirmNewPassword": "NewSecurePassword1!"
                                }
                                """.formatted(realCode)))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();

        assertEquals(wrongBody, expiredBody);
        assertEquals(
                objectMapper.readTree(wrongBody).path("message").asString(),
                objectMapper.readTree(expiredBody).path("message").asString()
        );
    }

    @Test
    void fiveWrongAttemptsInvalidateCode() throws Exception {
        String email = "oauth-attempts@example.test";
        UUID userId = createOAuthUser(email);
        String token = jwt.generateToken(email);
        String realCode = requestCodeAndExtractFromOutbox(email, token);
        String wrongCode = realCode.equals("000000") ? "999999" : "000000";

        for (int attempt = 1; attempt <= 5; attempt++) {
            mvc.perform(post("/api/user/me/password")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "code": "%s",
                                      "newPassword": "NewSecurePassword1!",
                                      "confirmNewPassword": "NewSecurePassword1!"
                                    }
                                    """.formatted(wrongCode)))
                    .andExpect(status().isBadRequest());

            if (attempt < 5) {
                Integer storedAttempts = jdbc.queryForObject(
                        "SELECT attempts FROM password_setup_codes WHERE user_id = ?",
                        Integer.class,
                        userId
                );
                assertEquals(attempt, storedAttempts);
            } else {
                Integer rowCount = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM password_setup_codes WHERE user_id = ?",
                        Integer.class,
                        userId
                );
                assertEquals(0, rowCount);
            }
        }

        // Now even the previously valid code must fail.
        mvc.perform(post("/api/user/me/password")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "%s",
                                  "newPassword": "NewSecurePassword1!",
                                  "confirmNewPassword": "NewSecurePassword1!"
                                }
                                """.formatted(realCode)))
                .andExpect(status().isBadRequest());

        assertNull(jdbc.queryForObject("SELECT password FROM users WHERE id = ?", String.class, userId));
    }

    @Test
    void accountWithExistingPasswordReturns409OnBothEndpoints() throws Exception {
        String email = "has-password@example.test";
        createPasswordUser(email, "ExistingPass123!");
        String token = jwt.generateToken(email);

        mvc.perform(post("/api/user/me/password/setup-code")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Account already has a password; use change-password"));

        mvc.perform(post("/api/user/me/password")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "123456",
                                  "newPassword": "AnotherPassword1!",
                                  "confirmNewPassword": "AnotherPassword1!"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Account already has a password; use change-password"));
    }

    @Test
    void rateLimitsSetupCodeRequestsAndUpsertsAfterCooldown() throws Exception {
        String email = "oauth-ratelimit@example.test";
        UUID userId = createOAuthUser(email);
        String token = jwt.generateToken(email);

        String firstCode = requestCodeAndExtractFromOutbox(email, token);
        String firstHash = jdbc.queryForObject(
                "SELECT code_hash FROM password_setup_codes WHERE user_id = ?", String.class, userId);

        mvc.perform(post("/api/user/me/password/setup-code")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isTooManyRequests());

        // Advance past the 1-minute cooldown and confirm upsert replaces the code and resets attempts.
        jdbc.update("UPDATE password_setup_codes SET attempts = 3 WHERE user_id = ?", userId);
        jdbc.update("DELETE FROM mail_outbox WHERE recipient = ?", email);
        when(clock.instant()).thenReturn(BASE_INSTANT.plusSeconds(61));

        String secondCode = requestCodeAndExtractFromOutbox(email, token);
        String secondHash = jdbc.queryForObject(
                "SELECT code_hash FROM password_setup_codes WHERE user_id = ?", String.class, userId);
        Integer attempts = jdbc.queryForObject(
                "SELECT attempts FROM password_setup_codes WHERE user_id = ?", Integer.class, userId);

        assertEquals(0, attempts);
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM password_setup_codes WHERE user_id = ?", Integer.class, userId));
        if (!firstCode.equals(secondCode)) {
            assertNotEquals(firstHash, secondHash);
        }
    }

    @Test
    void rejectsMismatchedOrOverbytePasswordAndChangePasswordPointsToSetupEndpoint() throws Exception {
        String email = "oauth-validation@example.test";
        createOAuthUser(email);
        String token = jwt.generateToken(email);
        String code = requestCodeAndExtractFromOutbox(email, token);

        mvc.perform(post("/api/user/me/password")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "%s",
                                  "newPassword": "ValidPassword1!",
                                  "confirmNewPassword": "DifferentPassword1!"
                                }
                                """.formatted(code)))
                .andExpect(status().isBadRequest());

        // 25 3-byte UTF-8 characters = 25 chars (passes @Size max 72) but 75 bytes (rejected by PasswordPolicy).
        String over72Utf8Bytes = "\u20AC".repeat(25);
        mvc.perform(post("/api/user/me/password")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "%s",
                                  "newPassword": "%s",
                                  "confirmNewPassword": "%s"
                                }
                                """.formatted(code, over72Utf8Bytes, over72Utf8Bytes)))
                .andExpect(status().isBadRequest());

        mvc.perform(patch("/api/user/change-password")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "currentPassword": "anyPassword1",
                                  "newPassword": "ValidPassword1!",
                                  "confirmNewPassword": "ValidPassword1!"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("POST /api/user/me/password/setup-code")));
    }

    @Test
    void unauthenticatedRequestsReturn401() throws Exception {
        mvc.perform(post("/api/user/me/password/setup-code"))
                .andExpect(status().isUnauthorized());

        mvc.perform(post("/api/user/me/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "123456",
                                  "newPassword": "ValidPassword1!",
                                  "confirmNewPassword": "ValidPassword1!"
                                }
                                """))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void cleanupPurgesOnlyExpiredPasswordSetupCodes() {
        UUID expiredUser = createOAuthUser("expired-cleanup@example.test");
        UUID activeUser = createOAuthUser("active-cleanup@example.test");
        LocalDateTime now = LocalDateTime.now(clock);

        jdbc.update(
                "INSERT INTO password_setup_codes(user_id, code_hash, expires_at, attempts, sent_at) VALUES (?, ?, ?, 0, ?)",
                expiredUser, "a".repeat(64), now.minusMinutes(1), now.minusMinutes(11)
        );
        jdbc.update(
                "INSERT INTO password_setup_codes(user_id, code_hash, expires_at, attempts, sent_at) VALUES (?, ?, ?, 0, ?)",
                activeUser, "b".repeat(64), now.plusMinutes(5), now.minusMinutes(5)
        );

        ReflectionTestUtils.setField(authRateLimiter, "jobsEnabled", true);
        try {
            authRateLimiter.cleanup();
        } finally {
            ReflectionTestUtils.setField(authRateLimiter, "jobsEnabled", false);
        }

        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM password_setup_codes WHERE user_id = ?", Integer.class, expiredUser));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM password_setup_codes WHERE user_id = ?", Integer.class, activeUser));
    }
}
