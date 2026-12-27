package io.noron.alerts;

import java.util.List;
import java.util.UUID;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/alerts")
public class AlertController {

    private final AlertService service;

    public AlertController(AlertService service) {
        this.service = service;
    }

    @GetMapping
    public List<AlertResponse> list(
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(required = false) AlertStatus status) {
        return service.list(limit, status);
    }

    @PostMapping("/{id}/acknowledge")
    public AlertResponse acknowledge(@PathVariable UUID id, Authentication authentication) {
        return service.acknowledge(id, authentication.getName());
    }

    @PostMapping("/{id}/resolve")
    public AlertResponse resolve(@PathVariable UUID id, Authentication authentication) {
        return service.resolve(id, authentication.getName());
    }
}
