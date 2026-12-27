package io.noron.security;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SecurityEventRepository extends JpaRepository<SecurityEventEntity, UUID> {

    @Query("""
            select event from SecurityEventEntity event
            where (:eventType is null or event.eventType = :eventType)
              and (:severity is null or event.severity = :severity)
            order by event.occurredAt desc
            """)
    List<SecurityEventEntity> search(
            @Param("eventType") String eventType,
            @Param("severity") SecurityEventSeverity severity,
            Pageable pageable);
}
