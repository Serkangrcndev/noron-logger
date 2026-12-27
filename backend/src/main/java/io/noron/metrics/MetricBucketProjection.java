package io.noron.metrics;

public interface MetricBucketProjection {

    Double getBucketEpochSeconds();

    Double getCpuUsage();

    Double getMemoryUsage();

    Double getDiskUsage();
}
