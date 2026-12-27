package io.noron.metrics;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MetricSampleRepository extends JpaRepository<MetricSampleEntity, UUID> {

    MetricSampleEntity findTop1ByServerIdOrderByRecordedAtDesc(UUID serverId);

    @Query(value = """
            with bucketed_samples as (
                select floor(extract(epoch from recorded_at) / :bucketSeconds) * :bucketSeconds
                           as bucket_epoch_seconds,
                       cpu_usage,
                       memory_usage,
                       disk_usage
                from metric_samples
                where recorded_at >= :since
            )
            select cast(bucket_epoch_seconds as double precision) as "bucketEpochSeconds",
                   avg(cpu_usage) as "cpuUsage",
                   avg(memory_usage) as "memoryUsage",
                   avg(disk_usage) as "diskUsage"
            from bucketed_samples
            group by bucket_epoch_seconds
            order by bucket_epoch_seconds
            """, nativeQuery = true)
    List<MetricBucketProjection> findBucketsSince(
            @Param("since") Instant since,
            @Param("bucketSeconds") long bucketSeconds);

    @Query("select avg(sample.cpuUsage) from MetricSampleEntity sample where sample.recordedAt >= :since")
    Double averageCpuSince(@Param("since") Instant since);

    @Query("select avg(sample.memoryUsage) from MetricSampleEntity sample where sample.recordedAt >= :since")
    Double averageMemorySince(@Param("since") Instant since);
}
