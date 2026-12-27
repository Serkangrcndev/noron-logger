package io.noron.servers;

import java.util.List;
import java.util.Locale;

import io.noron.metrics.MetricSampleEntity;
import io.noron.metrics.MetricSampleRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ServerService {

    private final ServerRepository servers;
    private final MetricSampleRepository metrics;

    public ServerService(ServerRepository servers, MetricSampleRepository metrics) {
        this.servers = servers;
        this.metrics = metrics;
    }

    @Transactional(readOnly = true)
    public List<ServerResponse> list(int limit, ServerStatus status, String search) {
        if (limit < 1 || limit > 100) {
            throw new IllegalArgumentException("limit 1 ile 100 arasında olmalıdır.");
        }
        String normalizedSearch = search == null || search.isBlank()
                ? ""
                : search.trim().toLowerCase(Locale.ROOT);

        return servers.search(status, normalizedSearch, PageRequest.of(0, limit)).stream()
                .map(this::toResponse)
                .toList();
    }

    private ServerResponse toResponse(ServerEntity server) {
        MetricSampleEntity latest = metrics.findTop1ByServerIdOrderByRecordedAtDesc(server.getId());
        return new ServerResponse(
                server.getId(),
                server.getDisplayName(),
                server.getHostname(),
                server.getIpAddress(),
                server.getOperatingSystem(),
                server.getStatus(),
                latest == null ? null : latest.getCpuUsage(),
                latest == null ? null : latest.getMemoryUsage(),
                latest == null ? null : latest.getDiskUsage(),
                server.getLastSeenAt());
    }
}
