package io.noron.collector.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;

class AgentConfigTest {

    @Test
    void defaultsToLocalComposeApiAndFiveSecondInterval() throws Exception {
        AgentConfig config = AgentConfig.fromEnvironment(Map.of("NORON_HOSTNAME", "test-node"));

        assertEquals("http://127.0.0.1:5173", config.apiBaseUrl().toString());
        assertEquals(5, config.intervalSeconds());
        assertEquals("test-node", config.hostname());
    }

    @Test
    void rejectsUnencryptedRemoteApiUrls() {
        assertThrows(IllegalArgumentException.class, () -> AgentConfig.fromEnvironment(Map.of(
                "NORON_API_URL", "http://noron.example.com",
                "NORON_HOSTNAME", "test-node")));
    }

    @Test
    void rejectsIntervalsOutsideTheSupportedRange() {
        assertThrows(IllegalArgumentException.class, () -> AgentConfig.fromEnvironment(Map.of(
                "NORON_COLLECTION_INTERVAL_SECONDS", "1",
                "NORON_HOSTNAME", "test-node")));
    }

    @Test
    void acceptsLegacyEnvironmentNamesDuringMigration() throws Exception {
        AgentConfig config = AgentConfig.fromEnvironment(Map.of(
                "NEXMON_API_URL", "https://nexmon.example.com",
                "NEXMON_HOSTNAME", "legacy-node",
                "NEXMON_COLLECTION_INTERVAL_SECONDS", "15",
                "NEXMON_AGENT_TOKEN_FILE", "legacy-token",
                "NEXMON_ENROLLMENT_TOKEN", "legacy-enrollment-token"));

        assertEquals("https://nexmon.example.com", config.apiBaseUrl().toString());
        assertEquals("legacy-node", config.hostname());
        assertEquals(15, config.intervalSeconds());
        assertEquals(Path.of("legacy-token").toAbsolutePath().normalize(), config.tokenFile());
        assertEquals("legacy-enrollment-token", config.enrollmentToken());
    }

    @Test
    void prefersNewEnvironmentNamesWhenBothAreSet() throws Exception {
        AgentConfig config = AgentConfig.fromEnvironment(Map.of(
                "NORON_API_URL", "https://noron.example.com",
                "NEXMON_API_URL", "https://nexmon.example.com",
                "NORON_HOSTNAME", "new-node",
                "NEXMON_HOSTNAME", "legacy-node"));

        assertEquals("https://noron.example.com", config.apiBaseUrl().toString());
        assertEquals("new-node", config.hostname());
    }
}
