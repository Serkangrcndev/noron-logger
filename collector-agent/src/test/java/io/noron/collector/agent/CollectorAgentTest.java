package io.noron.collector.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CollectorAgentTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void registerOnlyReusesTheSavedTokenWithoutStartingCollection() throws IOException {
        Path tokenFile = temporaryDirectory.resolve("agent-token");
        AgentTokenStore.write(tokenFile, "registered-agent-token");
        AgentConfig config = new AgentConfig(
                URI.create("http://127.0.0.1:5173"),
                "",
                tokenFile,
                "test-node",
                "Windows 11",
                5);
        CollectorAgent.registerOnly(config, new CollectorApiClient(config));

        assertEquals("registered-agent-token", AgentTokenStore.read(tokenFile));
    }
}
