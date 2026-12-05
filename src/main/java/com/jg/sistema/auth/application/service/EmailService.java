package com.jg.sistema.auth.application.service;

import com.jg.sistema.auth.application.port.in.SendCodeEmailUseCase;
import com.jg.sistema.auth.application.port.in.ResendEmailVerificationCodeUseCase;
import com.jg.sistema.auth.application.port.in.VerifyEmailUseCase;
import com.jg.sistema.auth.application.port.out.EmailSenderPort;
import com.jg.sistema.auth.domain.exception.VerifyCodeException;
import com.jg.sistema.auth.domain.model.EmailVerification;
import com.jg.sistema.user.application.port.out.UserRepositoryPort;
import com.jg.sistema.user.domain.exception.UserNotFoundException;
import com.jg.sistema.user.domain.model.User;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Locale;

@RequiredArgsConstructor
@Service
public class EmailService implements SendCodeEmailUseCase, VerifyEmailUseCase, ResendEmailVerificationCodeUseCase {
    private final Clock clock;

    private final EmailSenderPort emailSender;
    private final UserRepositoryPort userRepository;
    private final AuthRateLimiter limiter;

    @Value("${app.otp-secret:}")
    private String otpSecret;

    @Value("${spring.security.jwt.secretKey:}")
    private String jwtSecret;

    @PostConstruct
    void validateConfiguration() {
        resolveOtpSecret();
    }

    @Override
    @Transactional
    public void sendCodeToEmail(String email) {
        email = email.strip().toLowerCase(Locale.ROOT);
        limiter.check("resend:" + email, 1, Duration.ofMinutes(1));

        User user = userRepository.findByEmail(email).orElseThrow(() -> new UserNotFoundException("User not found"));
        issueAndSendCode(user);
    }

    @Override
    @Transactional
    public void verifyEmail(String email, String code) {
        email = email.strip().toLowerCase(Locale.ROOT);
        EmailVerification ev = emailSender.getEmailVerificationByEmail(email)
                .orElseThrow(() -> new VerifyCodeException("No verification code found for this email."));
        limiter.check("verify:"+email+":"+ev.id(),5,Duration.ofMinutes(5));
        if (ev.expiresAt() == null || LocalDateTime.now(clock).isAfter(ev.expiresAt())) {
            throw new VerifyCodeException("The verification code has expired.");
        }
        if (code == null || ev.code() == null) {
            throw new VerifyCodeException("The verification code is invalid.");
        }
        String expectedHash = hashOtp(email, code);
        if (!MessageDigest.isEqual(
                ev.code().getBytes(StandardCharsets.UTF_8),
                expectedHash.getBytes(StandardCharsets.UTF_8))) {
            throw new VerifyCodeException("The verification code is invalid.");
        }
        emailSender.verifyEmail(email);
        emailSender.deleteEmailVerificationById(ev.id());
    }

    @Override
    @Transactional
    public void resendEmailVerificationCode(String email) {
        email = email.strip().toLowerCase(Locale.ROOT);
        limiter.check("resend:" + email, 1, Duration.ofMinutes(1));

        userRepository.findByEmail(email)
                .filter(user -> !Boolean.TRUE.equals(user.isVerified()))
                .ifPresent(this::issueAndSendCode);
    }

    private void issueAndSendCode(User user) {
        String normalizedEmail = user.email().strip().toLowerCase(Locale.ROOT);
        emailSender.deleteEmailVerificationByEmail(normalizedEmail);

        String code = getOTP();
        String subject = "VERIFICATION CODE";
        String body = "Your verification code is: " + code + " this code expires in 5 minutes.";
        emailSender.sendEmail(normalizedEmail, subject, body);

        EmailVerification emailVerification = new EmailVerification(
                null,
                user.id(),
                hashOtp(normalizedEmail, code),
                normalizedEmail,
                LocalDateTime.now(clock).plusMinutes(5)
        );
        emailSender.saveEmailVerification(emailVerification);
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

    private String hashOtp(String normalizedEmail, String code) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(resolveOtpSecret(), "HmacSHA256"));
            byte[] digest = mac.doFinal((normalizedEmail + ":" + code).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Unable to compute OTP digest", e);
        }
    }

    private String getOTP() {
        String numbers = "0123456789";
        int len = 6;
        SecureRandom random = new SecureRandom();
        char[] otp = new char[len];
        for (int i = 0; i < len; i++) {
            otp[i] = numbers.charAt(random.nextInt(numbers.length()));
        }
        return new String(otp);
    }
}
