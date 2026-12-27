package io.noron.collector.agent;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.FileStore;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.Locale;

import com.sun.management.OperatingSystemMXBean;

public class HostMetricsCollector {

    private final OperatingSystemMXBean operatingSystem;
    private final FileStore rootFileStore;

    public HostMetricsCollector() throws IOException {
        if (!(ManagementFactory.getOperatingSystemMXBean() instanceof OperatingSystemMXBean bean)) {
            throw new IllegalStateException("This Java runtime does not expose host operating system metrics.");
        }
        this.operatingSystem = bean;

        if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
            this.rootFileStore = Files.getFileStore(Path.of(System.getProperty("user.home")));
        } else {
            Iterator<Path> roots = FileSystems.getDefault().getRootDirectories().iterator();
            if (!roots.hasNext()) {
                throw new IllegalStateException("No filesystem root is available for disk monitoring.");
            }
            this.rootFileStore = Files.getFileStore(roots.next());
        }
    }

    public HostMetrics collect() throws IOException {
        double cpuLoad = operatingSystem.getCpuLoad();
        long totalMemory = operatingSystem.getTotalMemorySize();
        long freeMemory = operatingSystem.getFreeMemorySize();
        long totalDisk = rootFileStore.getTotalSpace();
        long freeDisk = rootFileStore.getUnallocatedSpace();

        if (!Double.isFinite(cpuLoad) || cpuLoad < 0 || cpuLoad > 1) {
            throw new IllegalStateException("The operating system has not provided a valid CPU sample yet.");
        }
        if (totalMemory <= 0 || freeMemory < 0 || freeMemory > totalMemory) {
            throw new IllegalStateException("The operating system returned invalid memory metrics.");
        }
        if (totalDisk <= 0 || freeDisk < 0 || freeDisk > totalDisk) {
            throw new IllegalStateException("The root filesystem returned invalid disk metrics.");
        }

        return new HostMetrics(
                cpuLoad * 100,
                percentage(totalMemory - freeMemory, totalMemory),
                percentage(totalDisk - freeDisk, totalDisk));
    }

    private static double percentage(long used, long total) {
        return used * 100.0 / total;
    }
}
