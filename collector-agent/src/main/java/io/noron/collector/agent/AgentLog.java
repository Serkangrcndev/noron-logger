package io.noron.collector.agent;

record AgentLog(String level, String message, String serviceName, String occurredAt, String source) {
}
