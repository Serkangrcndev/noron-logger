package io.noron.collector.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AgentTokenStoreTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void persistsAndReloadsTheAgentToken() throws Exception {
        Path tokenFile = temporaryDirectory.resolve("agent-token");

        AgentTokenStore.write(tokenFile, "one-time-agent-token");

        assertEquals("one-time-agent-token", AgentTokenStore.read(tokenFile));
    }
}
