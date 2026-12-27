package io.noron.common;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

public enum TimeRange {
    ONE_HOUR("1h", Duration.ofHours(1)),
    ONE_DAY("24h", Duration.ofHours(24)),
    SEVEN_DAYS("7d", Duration.ofDays(7)),
    THIRTY_DAYS("30d", Duration.ofDays(30));

    private final String value;
    private final Duration duration;

    TimeRange(String value, Duration duration) {
        this.value = value;
        this.duration = duration;
    }

    public static Instant since(String value, Clock clock) {
        return clock.instant().minus(duration(value));
    }

    public static Duration duration(String value) {
        for (TimeRange range : values()) {
            if (range.value.equals(value)) {
                return range.duration;
            }
        }
        throw new IllegalArgumentException("Desteklenmeyen zaman aralığı: " + value);
    }
}
