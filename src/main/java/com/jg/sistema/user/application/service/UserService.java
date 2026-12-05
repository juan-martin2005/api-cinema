package com.jg.sistema.user.application.service;

import com.jg.sistema.auth.application.port.out.EncryptionPort;
import com.jg.sistema.auth.domain.exception.EmailAlreadyExistsException;
import com.jg.sistema.auth.domain.exception.InvalidCredentialException;
import com.jg.sistema.user.application.command.ChangePasswordCommand;
import com.jg.sistema.user.application.port.in.*;
import com.jg.sistema.user.application.port.out.RolRepositoryPort;
import com.jg.sistema.user.application.port.out.UserContextHolderPort;
import com.jg.sistema.user.application.port.out.UserRepositoryPort;
import com.jg.sistema.user.domain.exception.PasswordArgumentException;
import com.jg.sistema.user.domain.exception.RolNotFoundException;
import com.jg.sistema.user.domain.exception.UserNotFoundException;
import com.jg.sistema.user.domain.model.Role;
import com.jg.sistema.user.domain.model.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class UserService implements GetUserUseCase, CreateUserUseCase, RegisterUserUseCase, UpdateUserUseCase {

    private final UserRepositoryPort userRepository;
    private final EncryptionPort encryptionPort;
    private final UserContextHolderPort userContextHolder;
    private final RolRepositoryPort rolRepository;
    private final Clock clock;

    @Override
    @Transactional(readOnly = true)
    public List<User> findAll() {
        return userRepository.findAll();
    }

    @Override
    @Transactional(readOnly = true)
    public User findById(UUID id) {
        return userRepository.findById(id).orElseThrow(() -> new UserNotFoundException("User not found with id: " + id));
    }

    @Override
    @Transactional(readOnly = true)
    public User findByEmail(String email) {
        return userRepository.findByEmail(email).orElseThrow(() -> new UserNotFoundException("User not found with email: " + email));
    }

    @Override
    @Transactional(readOnly = true)
    public User findCurrentUser() {
        UUID id = userContextHolder.getCurrentUserId();
        if (id == null) {
            throw new UserNotFoundException("User is not authenticated");
        }
        return findById(id);
    }

    @Override
    @Transactional
    public void createUser(User user) {
        validatePassword(user.password());
        String password = encryptionPort.encode(user.password());
        userRepository.findByEmail(user.email()).ifPresent(existingUser -> {
            throw new EmailAlreadyExistsException("Email is already in use");
        });
        Set<Role> roles = user.roles().stream()
                .map(role -> rolRepository.findByName(role.name())
                        .orElseThrow(() -> new RolNotFoundException("Role not found: " + role.name())))
                .collect(Collectors.toSet());
        User newUser = user.create(
                user.id(),
                user.name(),
                user.lastName(),
                user.email(),
                password,
                roles,
                LocalDateTime.now(clock)
        );
        userRepository.save(newUser);

    }

    @Override
    @Transactional
    public void registerUser(User user) {
        validatePassword(user.password());
        String password = encryptionPort.encode(user.password());
        userRepository.findByEmail(user.email()).ifPresent(existingUser -> {
            throw new EmailAlreadyExistsException("Email is already in use");
        });
        Role role = rolRepository.findByName("USER").orElseThrow(() -> new RolNotFoundException("Default role not found: USER"));
        Set<Role> roles = Set.of(role);
        User newUser = user.register(
                user.id(),
                user.name(),
                user.lastName(),
                user.email(),
                password,
                roles,
                LocalDateTime.now(clock)
        );
        userRepository.save(newUser);
    }

    @Override
    @Transactional
    public void registerUserOauth2(String email, String name, String lastname) {
        if (userRepository.findByEmail(email).isEmpty()) {
            Role role = rolRepository.findByName("USER").orElseThrow(() -> new RolNotFoundException("Default role not found: USER"));
            Set<Role> roles = Set.of(role);
            LocalDateTime now = LocalDateTime.now(clock);
            User newUser = new User(
                    null,
                    name,
                    lastname,
                    email,
                    null,
                    true,
                    roles,
                    true,
                    now,
                    now
            );
            userRepository.save(newUser);
        }
    }

    @Override
    @Transactional
    public void toggleUserStatus(UUID id) {
        User user = userRepository.findByIdForUpdate(id).orElseThrow(() -> new UserNotFoundException("User not found with id: " + id));
        LocalDateTime now = LocalDateTime.now(clock);
        User updatedUser = Boolean.TRUE.equals(user.isActive()) ? user.deactivate(now) : user.activate(now);
        userRepository.updateStatus(id, Boolean.TRUE.equals(updatedUser.isActive()), updatedUser.updatedAt());
        userRepository.revokeSessions(id);
    }

    @Override
    @Transactional
    public void changePassword(ChangePasswordCommand changePassword) {
        UUID id = userContextHolder.getCurrentUserId();
        if (id == null) {
            throw new UserNotFoundException("User is not authenticated");
        }
        User user = userRepository.findByIdForUpdate(id).orElseThrow(() -> new UserNotFoundException("User not found with id: " + id));
        String newPassword = changePassword.newPassword();

        if (user.password() == null || user.password().isBlank()) {
            throw new PasswordArgumentException("This account uses external OAuth sign-in and does not have a local password");
        }

        if (!encryptionPort.matches(changePassword.currentPassword(), user.password())) {
            throw new InvalidCredentialException("Current password is incorrect");
        }

        validatePassword(newPassword);

        if(!newPassword.equals(changePassword.confirmNewPassword())) {
            throw new PasswordArgumentException("New password and confirm new password do not match");
        }
        if (encryptionPort.matches(changePassword.newPassword(), user.password())) {
            throw new PasswordArgumentException("New password cannot be the same as current password");
        }

        String encodedPassword = encryptionPort.encode(newPassword);
        User updatedUser = user.changePassword(encodedPassword, LocalDateTime.now(clock));
        userRepository.updatePassword(id, updatedUser.password(), updatedUser.updatedAt());
        userRepository.revokeSessions(id);
    }

    private void validatePassword(String password) {
        if (password == null || password.isBlank() || password.length() < 8 || password.length() > 72
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new PasswordArgumentException("Password must be between 8 and 72 characters and maximum 72 bytes in UTF-8");
        }
    }

}
