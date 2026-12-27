package io.noron.settings;

import java.util.List;

import io.noron.alerts.AlertSeverity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record AppSettingsUpdateRequest(
        @NotEmpty @Size(min = 4, max = 4) List<@Valid AlertRuleUpdateRequest> alertRules,
        @NotNull Boolean inAppNotificationsEnabled,
        @NotNull AlertSeverity notificationMinimumSeverity) {
}
