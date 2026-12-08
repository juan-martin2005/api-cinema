package com.jg.sistema.user.application.service;

import com.jg.sistema.auth.application.port.out.EmailSenderPort;
import com.jg.sistema.auth.application.port.out.EncryptionPort;
import com.jg.sistema.auth.application.service.AuthRateLimiter;
import com.jg.sistema.auth.application.service.OtpHasher;
import com.jg.sistema.auth.domain.exception.VerifyCodeException;
import com.jg.sistema.user.application.command.SetupPasswordCommand;
import com.jg.sistema.user.application.port.in.PasswordSetupUseCase;
import com.jg.sistema.user.application.port.out.PasswordSetupCodeRepositoryPort;
import com.jg.sistema.user.application.port.out.UserContextHolderPort;
import com.jg.sistema.user.application.port.out.UserRepositoryPort;
import com.jg.sistema.user.domain.exception.PasswordAlreadySetException;
import com.jg.sistema.user.domain.exception.PasswordArgumentException;
import com.jg.sistema.user.domain.exception.UserNotFoundException;
import com.jg.sistema.user.domain.model.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.UUID;

/**
 * Allows OAuth-only accounts (without a local password) to set an initial password via email OTP.
 */
@Service
@RequiredArgsConstructor
public class PasswordSetupService implements PasswordSetupUseCase {

    static final String PASSWORD_ALREADY_SET_MESSAGE = "Account already has a password; use change-password";
    static final String INVALID_OR_EXPIRED_CODE_MESSAGE = "Invalid or expired password setup code";
    private static final int MAX_ATTEMPTS = 5;
    private static final Duration CODE_TTL = Duration.ofMinutes(10);
    private static final Duration REQUEST_COOLDOWN = Duration.ofMinutes(1);

    private final UserRepositoryPort userRepository;
    private final UserContextHolderPort userContextHolder;
    private final PasswordSetupCodeRepositoryPort setupCodeRepository;
    private final EncryptionPort encryptionPort;
    private final EmailSenderPort emailSender;
    private final OtpHasher otpHasher;
    private final AuthRateLimiter limiter;
    private final Clock clock;

    private final SecureRandom secureRandom = new SecureRandom();

    @Override
    @Transactional
    public void requestSetupCode() {
        UUID userId = requireAuthenticatedUserId();
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new UserNotFoundException("User not found with id: " + userId));

        if (hasLocalPassword(user)) {
            throw new PasswordAlreadySetException(PASSWORD_ALREADY_SET_MESSAGE);
        }

        limiter.check("pwsetup:" + userId, 1, REQUEST_COOLDOWN);

        String normalizedEmail = user.email().strip().toLowerCase(Locale.ROOT);
        String code = generateOtp();
        String codeHash = otpHasher.hash(normalizedEmail, code);
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime expiresAt = now.plus(CODE_TTL);

        setupCodeRepository.upsert(userId, codeHash, expiresAt, now);
        emailSender.sendEmail(
                normalizedEmail,
                "PASSWORD SETUP CODE",
                "Your password setup code is: " + code + " this code expires in 10 minutes."
        );
    }

    @Override
    // Keep failed attempt increments and 5th-attempt deletions committed when VerifyCodeException is thrown.
    @Transactional(noRollbackFor = VerifyCodeException.class)
    public void setPassword(SetupPasswordCommand command) {
        UUID userId = requireAuthenticatedUserId();
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new UserNotFoundException("User not found with id: " + userId));

        if (hasLocalPassword(user)) {
            throw new PasswordAlreadySetException(PASSWORD_ALREADY_SET_MESSAGE);
        }

        var setupCode = setupCodeRepository.findByUserIdForUpdate(userId)
                .orElseThrow(() -> new VerifyCodeException(INVALID_OR_EXPIRED_CODE_MESSAGE));

        LocalDateTime now = LocalDateTime.now(clock);
        if (setupCode.expiresAt() == null || !now.isBefore(setupCode.expiresAt())) {
            throw new VerifyCodeException(INVALID_OR_EXPIRED_CODE_MESSAGE);
        }

        String normalizedEmail = user.email().strip().toLowerCase(Locale.ROOT);
        String candidateCode = command.code() == null ? "" : command.code().strip();
        String expectedHash = otpHasher.hash(normalizedEmail, candidateCode);

        if (setupCode.codeHash() == null || !MessageDigest.isEqual(
                setupCode.codeHash().getBytes(StandardCharsets.UTF_8),
                expectedHash.getBytes(StandardCharsets.UTF_8))) {
            int nextAttempts = setupCode.attempts() + 1;
            if (nextAttempts >= MAX_ATTEMPTS) {
                setupCodeRepository.deleteByUserId(userId);
            } else {
                setupCodeRepository.updateAttempts(userId, nextAttempts);
            }
            throw new VerifyCodeException(INVALID_OR_EXPIRED_CODE_MESSAGE);
        }

        PasswordPolicy.validate(command.newPassword());
        if (!command.newPassword().equals(command.confirmNewPassword())) {
            throw new PasswordArgumentException("New password and confirm new password do not match");
        }

        String encodedPassword = encryptionPort.encode(command.newPassword());
        userRepository.updatePassword(userId, encodedPassword, now);
        userRepository.revokeSessions(userId);
        setupCodeRepository.deleteByUserId(userId);
    }

    private UUID requireAuthenticatedUserId() {
        UUID userId = userContextHolder.getCurrentUserId();
        if (userId == null) {
            throw new UserNotFoundException("User is not authenticated");
        }
        return userId;
    }

    private static boolean hasLocalPassword(User user) {
        return user.password() != null && !user.password().isBlank();
    }

    private String generateOtp() {
        String numbers = "0123456789";
        int len = 6;
        char[] otp = new char[len];
        for (int i = 0; i < len; i++) {
            otp[i] = numbers.charAt(secureRandom.nextInt(numbers.length()));
        }
        return new String(otp);
    }
}
