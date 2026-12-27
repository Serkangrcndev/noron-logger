package io.noron.settings;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AlertWebhookOutboxRepository extends JpaRepository<AlertWebhookOutboxEntity, UUID> {

    @Query(value = """
            select * from alert_webhook_outbox
            where delivery_status = 'PENDING' and next_attempt_at <= :now
            order by created_at asc
            limit 1
            for update skip locked
            """, nativeQuery = true)
    Optional<AlertWebhookOutboxEntity> lockNextDue(@Param("now") Instant now);

    long countByDeliveryStatus(WebhookDeliveryStatus status);

    Optional<AlertWebhookOutboxEntity> findTop1ByOrderByCreatedAtDesc();

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update AlertWebhookOutboxEntity entry
            set entry.deliveryStatus = :pending,
                entry.attemptCount = 0,
                entry.nextAttemptAt = :now,
                entry.deliveredAt = null,
                entry.lastError = null
            where entry.deliveryStatus = :failed
            """)
    int retryFailed(
            @Param("pending") WebhookDeliveryStatus pending,
            @Param("failed") WebhookDeliveryStatus failed,
            @Param("now") Instant now);
}
