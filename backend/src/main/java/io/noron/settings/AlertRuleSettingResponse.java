package io.noron.settings;

import java.time.Instant;

import io.noron.alerts.AlertRuleKey;
import io.noron.alerts.AlertSeverity;

public record AlertRuleSettingResponse(
        AlertRuleKey ruleKey,
        boolean enabled,
        int thresholdValue,
        AlertSeverity severity,
        Instant updatedAt) {
}
