package io.noron.settings;

import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/settings/webhook")
public class WebhookSettingsController {

    private final WebhookConfigurationService service;

    public WebhookSettingsController(WebhookConfigurationService service) {
        this.service = service;
    }

    @GetMapping
    public WebhookSettingsResponse get() {
        return service.get();
    }

    @PutMapping
    public WebhookSettingsResponse update(
            @Valid @RequestBody WebhookConfigurationRequest request,
            Authentication authentication) {
        return service.update(request, authentication.getName());
    }

    @PostMapping("/test")
    public WebhookTestResponse test(Authentication authentication) {
        return service.sendTest(authentication.getName());
    }

    @PostMapping("/retry-failed")
    public WebhookRetryResponse retryFailed(Authentication authentication) {
        return service.retryFailed(authentication.getName());
    }
}
