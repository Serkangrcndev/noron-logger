package io.noron.settings;

import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/settings")
public class SettingsController {

    private final SettingsService settings;

    public SettingsController(SettingsService settings) {
        this.settings = settings;
    }

    @GetMapping
    public AppSettingsResponse get() {
        return settings.get();
    }

    @PutMapping
    public AppSettingsResponse update(
            @Valid @RequestBody AppSettingsUpdateRequest request,
            Authentication authentication) {
        return settings.update(request, authentication.getName());
    }
}
