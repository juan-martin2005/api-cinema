package com.jg.sistema.auth.application.service;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;

/**
 * Computes HMAC-SHA256 digests for email OTP codes.
 */
@Component
public class OtpHasher {

    @Value("${app.otp-secret:}")
    private String otpSecret;

    @Value("${spring.security.jwt.secretKey:}")
    private String jwtSecret;

    @PostConstruct
    void validateConfiguration() {
        resolveOtpSecret();
    }

    public String hash(String normalizedEmail, String code) {
        return hashWithSecret(normalizedEmail, code, resolveOtpSecret());
    }

    String hash(String normalizedEmail, String code, String overrideSecret) {
        byte[] secretBytes = (overrideSecret != null && !overrideSecret.isBlank())
                ? overrideSecret.getBytes(StandardCharsets.UTF_8)
                : resolveOtpSecret();
        return hashWithSecret(normalizedEmail, code, secretBytes);
    }

    private String hashWithSecret(String normalizedEmail, String code, byte[] secretBytes) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secretBytes, "HmacSHA256"));
            byte[] digest = mac.doFinal((normalizedEmail + ":" + code).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Unable to compute OTP digest", e);
        }
    }

    private byte[] resolveOtpSecret() {
        if (otpSecret != null && !otpSecret.isBlank()) {
            return otpSecret.getBytes(StandardCharsets.UTF_8);
        }
        if (jwtSecret != null && !jwtSecret.isBlank()) {
            return jwtSecret.getBytes(StandardCharsets.UTF_8);
        }
        throw new IllegalStateException("OTP secret is not configured");
    }
}
