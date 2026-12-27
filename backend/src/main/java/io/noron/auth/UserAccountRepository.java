package io.noron.auth;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserAccountRepository extends JpaRepository<UserAccountEntity, UUID> {

    Optional<UserAccountEntity> findByUsername(String username);

    List<UserAccountEntity> findAllByOrderByCreatedAtAsc();

    long countByRoleAndEnabledTrue(AuthRole role);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select user from UserAccountEntity user where user.username = :username")
    Optional<UserAccountEntity> findByUsernameForUpdate(@Param("username") String username);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select user from UserAccountEntity user where user.id = :id")
    Optional<UserAccountEntity> findByIdForUpdate(@Param("id") UUID id);
}
