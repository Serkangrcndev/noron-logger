package io.noron.collector.agent;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HostMetricsCollectorTest {

    @Test
    void collectsCpuMemoryAndDiskPercentages() throws Exception {
        HostMetricsCollector collector = new HostMetricsCollector();
        HostMetrics sample = null;
        for (int attempt = 0; attempt < 20 && sample == null; attempt++) {
            try {
                sample = collector.collect();
            } catch (IllegalStateException exception) {
                if (!exception.getMessage().contains("CPU sample yet")) {
                    throw exception;
                }
                Thread.sleep(100);
            }
        }

        assertNotNull(sample, "The operating system did not provide an initial CPU sample.");
        assertPercentage(sample.cpuUsage());
        assertPercentage(sample.memoryUsage());
        assertPercentage(sample.diskUsage());
    }

    private static void assertPercentage(double value) {
        assertTrue(Double.isFinite(value));
        assertTrue(value >= 0);
        assertTrue(value <= 100);
    }
}
