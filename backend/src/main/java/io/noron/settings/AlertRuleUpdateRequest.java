package io.noron.settings;

import io.noron.alerts.AlertRuleKey;
import io.noron.alerts.AlertSeverity;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record AlertRuleUpdateRequest(
        @NotNull AlertRuleKey ruleKey,
        boolean enabled,
        @Min(1) @Max(3600) int thresholdValue,
        @NotNull AlertSeverity severity) {
}
