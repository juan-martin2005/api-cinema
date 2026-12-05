package com.jg.sistema.user.infrastructure.persistence;

import com.jg.sistema.user.application.port.out.UserRepositoryPort;
import com.jg.sistema.user.domain.model.User;
import com.jg.sistema.user.infrastructure.persistence.entities.UserEntity;
import com.jg.sistema.user.infrastructure.persistence.mapper.UserMapper;
import com.jg.sistema.user.infrastructure.persistence.repositories.PostgreSqlUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Transactional(readOnly = true)
@Repository
@RequiredArgsConstructor
public class JpaUserRepository implements UserRepositoryPort {

    private final PostgreSqlUserRepository userRepository;
    private final JdbcTemplate jdbc;
    public long sessionVersion(String email) { return jdbc.queryForObject("SELECT session_version FROM users WHERE email=?",Long.class,email.strip().toLowerCase(Locale.ROOT)); }
    @Transactional
    public void revokeSessions(UUID userId) {
        jdbc.update("UPDATE users SET session_version=session_version+1 WHERE id=?",userId);
        jdbc.update("DELETE FROM refresh_token WHERE user_id=?",userId);
    }

    @Override
    public List<User> findAll() {
        return userRepository.findAll()
                .stream()
                .map(UserMapper::mapToDomain)
                .collect(Collectors.toList());
    }

    @Override
    public Optional<User> findById(UUID id) {
        return userRepository.findById(id)
                .map(UserMapper::mapToDomain);
    }

    @Override
    @Transactional
    public Optional<User> findByIdForUpdate(UUID id) {
        if (jdbc.queryForList("SELECT id FROM users WHERE id=? FOR UPDATE", id).isEmpty()) {
            return Optional.empty();
        }
        return userRepository.findById(id)
                .map(UserMapper::mapToDomain);
    }

    @Override
    public Optional<User> findByEmail(String email) {
        return userRepository.findByEmail(email.strip().toLowerCase(Locale.ROOT)).map(UserMapper::mapToDomain);
    }

    @Override
    public Optional<User> findByEmailWithRoles(String email) {
        return userRepository.findByEmailWithRoles(email).map(UserMapper::mapToDomain);
    }

    @Override
    @Transactional
    public void save(User user) {
        UserEntity userEntity = UserMapper.mapToEntity(user);
        userEntity.setEmail(userEntity.getEmail().strip().toLowerCase(Locale.ROOT));
        if (user.id() != null) {
            var versions = jdbc.queryForList("SELECT session_version FROM users WHERE id=? FOR UPDATE", Long.class, user.id());
            if (!versions.isEmpty() && versions.getFirst() != null) {
                userEntity.setSessionVersion(versions.getFirst());
            }
        }
        userRepository.saveAndFlush(userEntity);
    }

    @Override
    @Transactional
    public void updateStatus(UUID id, boolean isActive, LocalDateTime updatedAt) {
        userRepository.updateStatus(id, isActive, updatedAt);
    }

    @Override
    @Transactional
    public void updatePassword(UUID id, String password, LocalDateTime updatedAt) {
        userRepository.updatePassword(id, password, updatedAt);
    }

}
