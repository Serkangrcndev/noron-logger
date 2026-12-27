package io.noron.settings;

import java.time.Instant;
import java.util.List;

import io.noron.alerts.AlertSeverity;

public record AppSettingsResponse(
        List<AlertRuleSettingResponse> alertRules,
        boolean inAppNotificationsEnabled,
        AlertSeverity notificationMinimumSeverity,
        Instant updatedAt) {
}
