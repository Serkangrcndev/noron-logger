package io.noron.alerts;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AlertRepository extends JpaRepository<AlertEntity, UUID> {

    List<AlertEntity> findTop100ByOrderByOccurredAtDesc();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select alert from AlertEntity alert where alert.id = :id")
    Optional<AlertEntity> findByIdForUpdate(@Param("id") UUID id);

    List<AlertEntity> findTop100ByStatusOrderByOccurredAtDesc(AlertStatus status);

    List<AlertEntity> findByRuleKeyAndServerIdAndStatusIn(
            AlertRuleKey ruleKey,
            UUID serverId,
            Collection<AlertStatus> statuses);

    List<AlertEntity> findByRuleKeyAndStatusIn(
            AlertRuleKey ruleKey,
            Collection<AlertStatus> statuses);

    long countByStatus(AlertStatus status);

    long countByStatusAndSeverity(AlertStatus status, AlertSeverity severity);
}
