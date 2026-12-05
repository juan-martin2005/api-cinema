package com.jg.sistema.auth.infrastructure.security;

import com.jg.sistema.auth.application.port.out.TokenGeneratorPort;
import com.jg.sistema.user.application.port.out.UserRepositoryPort;
import com.jg.sistema.user.domain.model.Role;
import com.jg.sistema.user.domain.model.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class JwtService implements TokenGeneratorPort {

    @Value("${spring.security.jwt.secretKey}")
    private String secret;
    @Value("${spring.security.jwt.expiration}")
    private long expiration;
    private final UserRepositoryPort userRepository;
    private final Clock clock;

    @Override
    public String generateToken(String email) {
        try {
            Instant now = clock.instant();
            Date issuedAt = Date.from(now);
            Date expirationToken = Date.from(now.plusMillis(expiration));
            Map<String, Object> claims = getClaims(email);
            return Jwts.builder()
                    .subject(email)
                    .claims(claims)
                    .signWith(getSecretKey())
                    .issuedAt(issuedAt)
                    .expiration(expirationToken)
                    .compact();

        }catch (JwtException ex){
            throw new IllegalStateException("Unable to sign access token", ex);
        }
    }
    
    @Override
    public boolean validateToken(String token) {
        try {
            Jwts.parser()
                    .clock(() -> Date.from(clock.instant()))
                    .verifyWith(getSecretKey())
                    .build()
                    .parseSignedClaims(token);
            return true;
        }catch (JwtException ex){
            return false;
        }
    }

    @Override
    public String extractSubject(String token) {
        return extractAllClaims(token).getSubject();
    }

    public Map<String, Object> getClaims(String email) {
        User user = userRepository.findByEmailWithRoles(email).orElseThrow();
        Set<String> roles = user.roles() != null
                ? user.roles().stream().map(Role::name).collect(Collectors.toSet())
                : Collections.emptySet();
        Map<String, Object> claims = new HashMap<>();
        claims.put("sessionVersion", userRepository.sessionVersion(email));
        claims.put("name", user.name());
        claims.put("lastName", user.lastName());
        claims.put("roles", roles);
        claims.put("verified", user.isVerified());
        return claims;
    }
    public Claims extractAllClaims(String token) {
        return Jwts.parser()
                .clock(() -> Date.from(clock.instant()))
                .verifyWith(getSecretKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
    @PostConstruct
    void validateConfiguration() { getSecretKey(); }
    private SecretKey getSecretKey() {
        return Keys.hmacShaKeyFor(Base64.getDecoder().decode(secret));
    }
}
