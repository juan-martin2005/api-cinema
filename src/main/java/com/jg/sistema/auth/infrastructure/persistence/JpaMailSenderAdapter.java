package com.jg.sistema.auth.infrastructure.persistence;

import com.jg.sistema.auth.application.port.out.EmailSenderPort;
import com.jg.sistema.auth.domain.model.EmailVerification;
import com.jg.sistema.auth.infrastructure.persistence.entities.EmailVerificationEntity;
import com.jg.sistema.auth.infrastructure.persistence.mapper.EmailVerificationMapper;
import com.jg.sistema.auth.infrastructure.persistence.repository.PostgreSqlEmailVerificationRepository;
import com.jg.sistema.user.domain.exception.UserNotFoundException;
import com.jg.sistema.user.infrastructure.persistence.entities.UserEntity;
import com.jg.sistema.user.infrastructure.persistence.repositories.PostgreSqlUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
@RequiredArgsConstructor
public class JpaMailSenderAdapter implements EmailSenderPort {

    private final MailOutbox outbox;
    private final PostgreSqlEmailVerificationRepository emailVerificationRepository;
    private final PostgreSqlUserRepository userRepository;

    @Override
    public Optional<EmailVerification> getEmailVerificationByEmail(String email) {
        return emailVerificationRepository.findByEmail(email).map(EmailVerificationMapper::mapToDomain);
    }

    @Override
    public void sendEmail(String to, String subject, String body) { outbox.enqueue(to,subject,body); }

    @Override
    public void saveEmailVerification(EmailVerification emailVerification) {
        UserEntity userEntity = userRepository.getReferenceById(emailVerification.userId());
        EmailVerificationEntity entity = EmailVerificationMapper.mapToEntity(emailVerification);
        entity.setUser(userEntity);
        emailVerificationRepository.save(entity);
    }

    @Override
    public void verifyEmail(String email) {
        UserEntity userEntity = userRepository.findByEmail(email)
                .orElseThrow(() -> new UserNotFoundException("User not found with email: " + email));
        if (!Boolean.TRUE.equals(userEntity.getIsVerified())) userEntity.setIsActive(true);
        userEntity.setIsVerified(true);
        userRepository.save(userEntity);
    }

    @Override
    public void deleteEmailVerificationById(Long id) {
        emailVerificationRepository.deleteById(id);
    }

    @Override
    public void deleteEmailVerificationByEmail(String email) {
        emailVerificationRepository.deleteByEmail(email);
        emailVerificationRepository.flush();
    }


}
