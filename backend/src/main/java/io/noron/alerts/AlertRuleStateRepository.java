package io.noron.alerts;

import java.util.Optional;
import java.util.List;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AlertRuleStateRepository extends JpaRepository<AlertRuleStateEntity, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select state from AlertRuleStateEntity state where state.id = :id")
    Optional<AlertRuleStateEntity> findByIdForUpdate(@Param("id") String id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<AlertRuleStateEntity> findAllByRuleKeyAndFiringTrue(AlertRuleKey ruleKey);
}
