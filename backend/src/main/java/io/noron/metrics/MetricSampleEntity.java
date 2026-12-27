package io.noron.metrics;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "metric_samples")
public class MetricSampleEntity {

    @Id
    private UUID id;

    @Column(name = "server_id", nullable = false)
    private UUID serverId;

    @Column(name = "cpu_usage", nullable = false)
    private double cpuUsage;

    @Column(name = "memory_usage", nullable = false)
    private double memoryUsage;

    @Column(name = "disk_usage", nullable = false)
    private double diskUsage;

    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt;

    protected MetricSampleEntity() {
    }

    public MetricSampleEntity(
            UUID id,
            UUID serverId,
            double cpuUsage,
            double memoryUsage,
            double diskUsage,
            Instant recordedAt) {
        this.id = id;
        this.serverId = serverId;
        this.cpuUsage = cpuUsage;
        this.memoryUsage = memoryUsage;
        this.diskUsage = diskUsage;
        this.recordedAt = recordedAt;
    }

    public UUID getServerId() { return serverId; }
    public double getCpuUsage() { return cpuUsage; }
    public double getMemoryUsage() { return memoryUsage; }
    public double getDiskUsage() { return diskUsage; }
    public Instant getRecordedAt() { return recordedAt; }
}
