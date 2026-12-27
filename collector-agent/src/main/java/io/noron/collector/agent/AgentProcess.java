package io.noron.collector.agent;

record AgentProcess(long processId, String processName, double cpuUsage, long memoryBytes, String startedAt) {
}
