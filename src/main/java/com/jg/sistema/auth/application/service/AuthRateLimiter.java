package com.jg.sistema.auth.application.service;
import java.time.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.HexFormat;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.TOO_MANY_REQUESTS;
@Service @RequiredArgsConstructor
public class AuthRateLimiter {
    private final JdbcTemplate jdbc;
    private final PlatformTransactionManager manager;
    private final Clock clock;
    @Value("${app.jobs-enabled:true}") private boolean jobsEnabled;
    @Scheduled(fixedDelay=300000)
    public void cleanup() {
        if(!jobsEnabled) return;
        LocalDateTime now = LocalDateTime.now(clock);
        jdbc.update("DELETE FROM auth_limits WHERE expires_at<?", now.minusDays(1));
        jdbc.update("DELETE FROM oauth_codes WHERE expires_at<?", now);
        jdbc.update("DELETE FROM refresh_token WHERE expiry_date<?", OffsetDateTime.ofInstant(Instant.now(clock), ZoneOffset.UTC));
        jdbc.update("DELETE FROM email_verifications WHERE expires_at<?", now);
        jdbc.update("DELETE FROM password_setup_codes WHERE expires_at<?", now);
        jdbc.update("DELETE FROM mail_outbox WHERE sent=TRUE AND next_attempt<?", now.minusDays(7));
        jdbc.update("UPDATE mail_outbox SET body='' WHERE sent=FALSE AND attempts>=5 AND body<>'' AND next_attempt<?", now.minusHours(24));
    }
    public void check(String key, int limit, Duration window) {
        var tx = new TransactionTemplate(manager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        int attempts = tx.execute(status -> {
            String bucket = digest(key.toLowerCase(Locale.ROOT).strip());
            var now = LocalDateTime.now(clock);
            jdbc.update("INSERT INTO auth_limits(bucket,attempts,expires_at) VALUES (?,0,?) ON CONFLICT DO NOTHING",bucket,now.plus(window));
            jdbc.queryForList("SELECT bucket FROM auth_limits WHERE bucket=? FOR UPDATE",bucket);
            jdbc.update("UPDATE auth_limits SET attempts=0, expires_at=? WHERE bucket=? AND expires_at<=?",now.plus(window),bucket,now);
            jdbc.update("UPDATE auth_limits SET attempts=attempts+1 WHERE bucket=?",bucket);
            return jdbc.queryForObject("SELECT attempts FROM auth_limits WHERE bucket=?",Integer.class,bucket);
        });
        if (attempts > limit) throw new ResponseStatusException(TOO_MANY_REQUESTS,"Too many attempts; try again later");
    }
    public static String digest(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
