package com.jg.sistema.auth.application.service;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;
import com.jg.sistema.user.application.port.out.*;
import com.jg.sistema.user.application.port.in.RegisterUserUseCase;
import com.jg.sistema.auth.application.command.TokenPair;
import com.jg.sistema.auth.application.port.out.TokenGeneratorPort;
import com.jg.sistema.auth.application.port.in.RefreshTokenUseCase;
import com.jg.sistema.user.domain.model.User;
@Service @RequiredArgsConstructor
public class OAuthAccountService {
    private final JdbcTemplate jdbc;
    private final UserRepositoryPort users;
    private final RegisterUserUseCase registration;
    private final TokenGeneratorPort tokens;
    private final RefreshTokenUseCase refresh;
    private final UserContextHolderPort current;
    private final Clock clock;
    @Transactional
    public String issue(String provider, String subject, String email, String name, String lastName) {
        if (subject==null || email==null || email.isBlank()) throw new ResponseStatusException(BAD_REQUEST,"Provider must supply a verified email");
        email=email.strip().toLowerCase(Locale.ROOT);
        var ids=jdbc.queryForList("SELECT user_id FROM oauth_identities WHERE provider=? AND subject=?",UUID.class,provider,subject);
        UUID userId;
        if (!ids.isEmpty()) {
            userId=ids.getFirst();
        } else {
            var existing=users.findByEmail(email);
            if (existing.isPresent()) {
                var existingUser=existing.get();
                userId=existingUser.id();
                if (!Boolean.TRUE.equals(existingUser.isVerified())) {
                    // Mitigate pre-account-takeover when a provider proves email ownership over an unverified local account.
                    LocalDateTime now=LocalDateTime.now(clock);
                    users.updatePassword(userId,null,now);
                    users.updateStatus(userId,true,now);
                    jdbc.update("UPDATE users SET is_verified=TRUE, updated_at=? WHERE id=?",now,userId);
                    users.revokeSessions(userId);
                }
                enabled(userId);
                userId=linkIdentity(provider,subject,userId);
            } else {
                registration.registerUserOauth2(email,name,lastName);
                userId=users.findByEmail(email).orElseThrow().id();
                userId=linkIdentity(provider,subject,userId);
            }
        }
        enabled(userId);
        String code=UUID.randomUUID().toString()+UUID.randomUUID();
        jdbc.update("INSERT INTO oauth_codes(code_hash,user_id,provider,subject,email,expires_at) VALUES (?,?,?,?,?,?)",AuthRateLimiter.digest(code),userId,provider,subject,email,LocalDateTime.now(clock).plusMinutes(2));
        return code;
    }
    @Transactional
    public TokenPair exchange(String code, boolean link) {
        var rows=jdbc.queryForList("SELECT * FROM oauth_codes WHERE code_hash=? AND expires_at>? FOR UPDATE",AuthRateLimiter.digest(code),LocalDateTime.now(clock));
        if(rows.isEmpty()) throw new ResponseStatusException(UNAUTHORIZED,"Invalid or expired code");
        var row=rows.getFirst(); UUID id=(UUID)row.get("user_id");
        if(link) {
            UUID caller=current.getCurrentUserId();
            if(caller==null || !caller.equals(id))
                throw new ResponseStatusException(CONFLICT,"Sign in to your existing account and link this provider");
        }
        var user=enabled(id);
        jdbc.update("DELETE FROM oauth_codes WHERE code_hash=?",AuthRateLimiter.digest(code));
        return new TokenPair(tokens.generateToken(user.email()),refresh.createRefreshToken(id));
    }
    private UUID linkIdentity(String provider, String subject, UUID userId) {
        try {
            int inserted=jdbc.update("INSERT INTO oauth_identities(provider,subject,user_id) VALUES (?,?,?) ON CONFLICT DO NOTHING",provider,subject,userId);
            if(inserted>0) return userId;
        } catch(DuplicateKeyException ignored) {
            // Concurrent first login won the PK race; re-read the winning identity.
        }
        var ids=jdbc.queryForList("SELECT user_id FROM oauth_identities WHERE provider=? AND subject=?",UUID.class,provider,subject);
        if(ids.isEmpty()) throw new ResponseStatusException(CONFLICT,"OAuth identity could not be resolved");
        return ids.getFirst();
    }
    private User enabled(UUID id) {
        var user=users.findById(id).orElseThrow();
        if(!Boolean.TRUE.equals(user.isActive()) || !Boolean.TRUE.equals(user.isVerified())) throw new ResponseStatusException(UNAUTHORIZED,"Account disabled");
        return user;
    }
}
