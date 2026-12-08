package com.jg.sistema;

import com.jg.sistema.auth.application.port.out.EncryptionPort;
import com.jg.sistema.auth.application.service.AuthenticationService;
import com.jg.sistema.auth.application.service.OAuthAccountService;
import com.jg.sistema.auth.domain.exception.InvalidCredentialException;
import com.jg.sistema.auth.infrastructure.security.JwtService;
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
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class OAuthLinkingTests {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired OAuthAccountService oauth;
    @Autowired AuthenticationService authenticationService;
    @Autowired JwtService jwt;
    @Autowired EncryptionPort encryptionPort;
    @Autowired UserDetailsService details;

    @MockitoBean PaymentGateway gateway;
    @MockitoBean Clock clock;

    UUID ownerId;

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

        ownerId = UUID.randomUUID();
        jdbc.update("INSERT INTO users(id,email,is_active,is_verified) VALUES (?,'owner@example.test',TRUE,TRUE)", ownerId);
        jdbc.update("INSERT INTO user_roles(user_id,role_id) SELECT ?,id FROM roles WHERE name='USER'", ownerId);
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
        TestSecurityContextHolder.clearContext();
    }

    @Test
    void googleThenFacebookWithSameEmailLinksSingleUserAndTwoIdentities() {
        String email = "multi@example.test";
        String googleCode = oauth.issue("google", "google-sub-1", email, "Multi", "User");
        String facebookCode = oauth.issue("facebook", "fb-id-1", email, "Multi", "User");

        var googleTokens = oauth.exchange(googleCode, false);
        var facebookTokens = oauth.exchange(facebookCode, false);

        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email=?", Integer.class, email));
        UUID userId = jdbc.queryForObject("SELECT id FROM users WHERE email=?", UUID.class, email);
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM oauth_identities WHERE user_id=?", Integer.class, userId));
        assertEquals(email, jwt.extractSubject(googleTokens.accessToken()));
        assertEquals(email, jwt.extractSubject(facebookTokens.accessToken()));

        List<UUID> tokenUsers = jdbc.queryForList("SELECT user_id FROM refresh_token", UUID.class);
        assertEquals(2, tokenUsers.size());
        assertTrue(tokenUsers.stream().allMatch(userId::equals));
    }

    @Test
    void existingVerifiedLocalAccountLinksAndKeepsPasswordLogin() {
        UUID localId = UUID.randomUUID();
        String email = "local-verified@example.test";
        String encoded = encryptionPort.encode("SecretPass123");
        jdbc.update(
                "INSERT INTO users(id,name,last_name,email,password,is_active,is_verified,session_version) VALUES (?,?,?,?,?,TRUE,TRUE,0)",
                localId, "Local", "Verified", email, encoded
        );
        jdbc.update("INSERT INTO user_roles(user_id,role_id) SELECT ?,id FROM roles WHERE name='USER'", localId);

        String code = oauth.issue("google", "google-verified-sub", email, "Local", "Verified");
        var oauthTokens = oauth.exchange(code, false);

        assertNotNull(oauthTokens.accessToken());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM oauth_identities WHERE user_id=?", Integer.class, localId));
        assertEquals(encoded, jdbc.queryForObject("SELECT password FROM users WHERE id=?", String.class, localId));
        assertEquals(0L, jdbc.queryForObject("SELECT session_version FROM users WHERE id=?", Long.class, localId));

        var passwordTokens = authenticationService.authenticate(email, "SecretPass123");
        assertNotNull(passwordTokens.accessToken());
        assertEquals(email, jwt.extractSubject(passwordTokens.accessToken()));
    }

    @Test
    void existingUnverifiedLocalAccountLinksClearsPasswordVerifiesAndBumpsSessionVersion() {
        UUID unverifiedId = UUID.randomUUID();
        String email = "local-unverified@example.test";
        String encoded = encryptionPort.encode("AttackerPass123");
        jdbc.update(
                "INSERT INTO users(id,name,last_name,email,password,is_active,is_verified,session_version) VALUES (?,?,?,?,?,FALSE,FALSE,0)",
                unverifiedId, "Local", "Unverified", email, encoded
        );
        jdbc.update("INSERT INTO user_roles(user_id,role_id) SELECT ?,id FROM roles WHERE name='USER'", unverifiedId);

        String code = oauth.issue("google", "google-unverified-sub", email, "Local", "Unverified");
        var oauthTokens = oauth.exchange(code, false);

        assertNotNull(oauthTokens.accessToken());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM oauth_identities WHERE user_id=?", Integer.class, unverifiedId));
        assertNull(jdbc.queryForObject("SELECT password FROM users WHERE id=?", String.class, unverifiedId));
        assertTrue(Boolean.TRUE.equals(jdbc.queryForObject("SELECT is_verified FROM users WHERE id=?", Boolean.class, unverifiedId)));
        assertTrue(Boolean.TRUE.equals(jdbc.queryForObject("SELECT is_active FROM users WHERE id=?", Boolean.class, unverifiedId)));
        assertEquals(1L, jdbc.queryForObject("SELECT session_version FROM users WHERE id=?", Long.class, unverifiedId));

        assertThrows(InvalidCredentialException.class, () -> authenticationService.authenticate(email, "AttackerPass123"));
    }

    @Test
    void existingVerifiedButDeactivatedAccountIsRejectedWith401WithoutReactivation() {
        UUID deactivatedId = UUID.randomUUID();
        String email = "deactivated@example.test";
        jdbc.update(
                "INSERT INTO users(id,name,last_name,email,is_active,is_verified) VALUES (?,?,?,?,FALSE,TRUE)",
                deactivatedId, "Disabled", "User", email
        );
        jdbc.update("INSERT INTO user_roles(user_id,role_id) SELECT ?,id FROM roles WHERE name='USER'", deactivatedId);

        ResponseStatusException issueEx = assertThrows(
                ResponseStatusException.class,
                () -> oauth.issue("google", "google-disabled-sub", email, "Disabled", "User")
        );
        assertEquals(401, issueEx.getStatusCode().value());
        assertFalse(Boolean.TRUE.equals(jdbc.queryForObject("SELECT is_active FROM users WHERE id=?", Boolean.class, deactivatedId)));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM oauth_identities WHERE user_id=?", Integer.class, deactivatedId));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM oauth_codes", Integer.class));

        jdbc.update("UPDATE users SET is_active=TRUE WHERE id=?", deactivatedId);
        String code = oauth.issue("google", "google-disabled-sub", email, "Disabled", "User");
        jdbc.update("UPDATE users SET is_active=FALSE WHERE id=?", deactivatedId);

        ResponseStatusException exchangeEx = assertThrows(
                ResponseStatusException.class,
                () -> oauth.exchange(code, false)
        );
        assertEquals(401, exchangeEx.getStatusCode().value());
        assertFalse(Boolean.TRUE.equals(jdbc.queryForObject("SELECT is_active FROM users WHERE id=?", Boolean.class, deactivatedId)));
    }

    @Test
    void linkEndpointRejectsCodeBelongingToAnotherUserWith409() throws Exception {
        UUID otherId = UUID.randomUUID();
        jdbc.update("INSERT INTO users(id,email,is_active,is_verified) VALUES (?,'other@example.test',TRUE,TRUE)", otherId);
        jdbc.update("INSERT INTO user_roles(user_id,role_id) SELECT ?,id FROM roles WHERE name='USER'", otherId);

        String otherCode = oauth.issue("facebook", "fb-other-sub", "other@example.test", "Other", "User");
        String ownerToken = jwt.generateToken("owner@example.test");

        mvc.perform(post("/api/auth/oauth/link")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + otherCode + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        var ownerPrincipal = details.loadUserByUsername("owner@example.test");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(ownerPrincipal, null, ownerPrincipal.getAuthorities())
        );
        ResponseStatusException directEx = assertThrows(ResponseStatusException.class, () -> oauth.exchange(otherCode, true));
        assertEquals(409, directEx.getStatusCode().value());
        clear();

        String otherToken = jwt.generateToken("other@example.test");
        mvc.perform(post("/api/auth/oauth/link")
                        .header("Authorization", "Bearer " + otherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + otherCode + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty());
    }

    @Test
    void concurrentFirstLoginWithSameProviderSubjectResolvesSingleIdentity() throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Callable<String> task = () -> {
                barrier.await();
                return oauth.issue("google", "race-sub-1", "owner@example.test", "Owner", "User");
            };
            var first = executor.submit(task);
            var second = executor.submit(task);
            String codeA = first.get(15, TimeUnit.SECONDS);
            String codeB = second.get(15, TimeUnit.SECONDS);

            assertEquals(1, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM oauth_identities WHERE provider='google' AND subject='race-sub-1'",
                    Integer.class
            ));
            assertEquals("owner@example.test", jwt.extractSubject(oauth.exchange(codeA, false).accessToken()));
            assertEquals("owner@example.test", jwt.extractSubject(oauth.exchange(codeB, false).accessToken()));
        }
    }
}
