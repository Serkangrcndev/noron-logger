package io.noron.retention;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

@ExtendWith(MockitoExtension.class)
class DataRetentionServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-27T14:00:00Z");
    private static final int BATCH_SIZE = 5_000;

    @Mock
    private JdbcTemplate jdbcTemplate;

    private DataRetentionService service;

    @BeforeEach
    void setUp() {
        service = new DataRetentionService(
                jdbcTemplate,
                Clock.fixed(NOW, ZoneOffset.UTC),
                90,
                180,
                365);
    }

    @Test
    void deletesEachDataCategoryUsingItsConfiguredCutoffInBoundedBatches() {
        when(jdbcTemplate.update(anyString(), any(Timestamp.class), anyInt())).thenReturn(0);

        service.purgeExpiredData();

        verify(jdbcTemplate).update(
                contains("from metric_samples"),
                eq(Timestamp.from(NOW.minusSeconds(90L * 24 * 60 * 60))),
                eq(BATCH_SIZE));
        verify(jdbcTemplate).update(
                contains("from log_entries"),
                eq(Timestamp.from(NOW.minusSeconds(180L * 24 * 60 * 60))),
                eq(BATCH_SIZE));
        verify(jdbcTemplate).update(
                contains("from security_events"),
                eq(Timestamp.from(NOW.minusSeconds(365L * 24 * 60 * 60))),
                eq(BATCH_SIZE));
    }

    @Test
    void capsWorkPerCategoryWhenManyExpiredRowsRemain() {
        when(jdbcTemplate.update(anyString(), any(Timestamp.class), anyInt())).thenReturn(BATCH_SIZE);

        service.purgeExpiredData();

        verify(jdbcTemplate, times(20)).update(contains("from metric_samples"), any(Timestamp.class), eq(BATCH_SIZE));
        verify(jdbcTemplate, times(20)).update(contains("from log_entries"), any(Timestamp.class), eq(BATCH_SIZE));
        verify(jdbcTemplate, times(20)).update(contains("from security_events"), any(Timestamp.class), eq(BATCH_SIZE));
    }

    @Test
    void rejectsNonPositiveRetentionPeriods() {
        assertThrows(IllegalArgumentException.class, () -> new DataRetentionService(
                jdbcTemplate,
                Clock.fixed(NOW, ZoneOffset.UTC),
                0,
                180,
                365));
    }
}
