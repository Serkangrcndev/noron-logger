package io.noron.collector;

import java.util.UUID;

public record ServerRegistrationResponse(UUID serverId, String hostname, String agentToken) {
}
