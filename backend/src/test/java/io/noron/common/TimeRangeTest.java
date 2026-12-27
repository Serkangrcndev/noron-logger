package io.noron.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

class TimeRangeTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-12-27T00:00:00Z"), ZoneOffset.UTC);

    @Test
    void resolvesSupportedRangesRelativeToTheProvidedClock() {
        assertEquals(Instant.parse("2026-12-26T00:00:00Z"), TimeRange.since("24h", clock));
        assertEquals(Instant.parse("2026-12-20T00:00:00Z"), TimeRange.since("7d", clock));
    }

    @Test
    void rejectsUnknownRanges() {
        assertThrows(IllegalArgumentException.class, () -> TimeRange.since("90d", clock));
    }
}
