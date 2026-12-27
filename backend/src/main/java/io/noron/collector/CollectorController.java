package io.noron.collector;

import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/collector")
public class CollectorController {

    private final CollectorService service;

    public CollectorController(CollectorService service) {
        this.service = service;
    }

    @PostMapping("/servers")
    public ServerRegistrationResponse registerServer(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @Valid @RequestBody RegisterServerRequest request) {
        return service.registerServer(authorization, request);
    }

    @PostMapping("/metrics")
    public ResponseEntity<Void> ingestMetric(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @Valid @RequestBody MetricIngestionRequest request) {
        service.ingestMetric(authorization, request);
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/logs")
    public ResponseEntity<LogsAcceptedResponse> ingestLogs(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @Valid @RequestBody LogBatchRequest request) {
        int acceptedCount = service.ingestLogs(authorization, request);
        return ResponseEntity.accepted().body(new LogsAcceptedResponse(acceptedCount));
    }

    @PostMapping("/processes")
    public ResponseEntity<Void> ingestProcesses(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @Valid @RequestBody ProcessSnapshotRequest request) {
        service.ingestProcesses(authorization, request);
        return ResponseEntity.accepted().build();
    }
}
