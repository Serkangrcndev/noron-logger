package io.noron.collector.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class WindowsActivityCollectorTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void eventLogsIncludeOnlyApprovedMetadataAndDoNotForwardEventMessages() throws Exception {
        var row = objectMapper.readTree("""
                {
                  "logName": "System",
                  "recordId": "1234",
                  "eventId": 7001,
                  "provider": "Service Control Manager",
                  "level": 2,
                  "createdAt": "2026-12-27T15:00:00Z",
                  "message": "Sensitive event details"
                }
                """);

        AgentLog log = WindowsActivityCollector.toWindowsEventLog(row);

        assertEquals("ERROR", log.level());
        assertEquals("Service Control Manager", log.serviceName());
        assertEquals("windows-event", log.source());
        assertEquals("Windows System event 7001 (ERROR).", log.message());
        assertFalse(log.message().contains("Sensitive"));
    }

    @Test
    void eventCollectorDoesNotReadSecurityLogRecords() throws Exception {
        var row = objectMapper.readTree("""
                {
                  "logName": "Security",
                  "recordId": "1234",
                  "eventId": 4624,
                  "provider": "Microsoft-Windows-Security-Auditing",
                  "level": 2,
                  "createdAt": "2026-12-27T15:00:00Z"
                }
                """);

        assertNull(WindowsActivityCollector.toWindowsEventLog(row));
    }
}
