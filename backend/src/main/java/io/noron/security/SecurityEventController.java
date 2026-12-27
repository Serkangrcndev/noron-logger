package io.noron.security;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/security/events")
public class SecurityEventController {

    private final SecurityEventService service;

    public SecurityEventController(SecurityEventService service) {
        this.service = service;
    }

    @GetMapping
    public List<SecurityEventResponse> list(
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(required = false) String eventType,
            @RequestParam(required = false) SecurityEventSeverity severity) {
        return service.list(limit, eventType, severity);
    }
}
