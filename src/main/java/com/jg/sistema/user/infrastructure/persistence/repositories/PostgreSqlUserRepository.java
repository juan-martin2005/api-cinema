package com.jg.sistema.user.infrastructure.persistence.repositories;

import com.jg.sistema.user.infrastructure.persistence.entities.UserEntity;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PostgreSqlUserRepository extends JpaRepository<UserEntity, UUID> {
    @Override
    @EntityGraph(attributePaths = "roles")
    List<UserEntity> findAll();

    @Override
    @EntityGraph(attributePaths = "roles")
    Optional<UserEntity> findById(UUID id);

    @EntityGraph(attributePaths = "roles")
    Optional<UserEntity> findByEmail(String email);

    @Query("SELECT u FROM UserEntity u LEFT JOIN FETCH u.roles WHERE u.email = :email ")
    Optional<UserEntity> findByEmailWithRoles(String email);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE UserEntity u SET u.isActive = :isActive, u.updatedAt = :updatedAt WHERE u.id = :id")
    int updateStatus(@Param("id") UUID id, @Param("isActive") boolean isActive, @Param("updatedAt") LocalDateTime updatedAt);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE UserEntity u SET u.password = :password, u.updatedAt = :updatedAt WHERE u.id = :id")
    int updatePassword(@Param("id") UUID id, @Param("password") String password, @Param("updatedAt") LocalDateTime updatedAt);

}
