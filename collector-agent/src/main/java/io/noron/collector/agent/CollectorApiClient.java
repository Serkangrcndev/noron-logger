package io.noron.collector.agent;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

final class CollectorApiClient {

    private static final String API_PREFIX = "/api/v1/collector";

    private final AgentConfig config;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    CollectorApiClient(AgentConfig config) {
        this.config = config;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        this.objectMapper = new ObjectMapper();
    }

    String register() throws IOException, InterruptedException {
        Map<String, String> body = Map.of(
                "hostname", config.hostname(),
                "operatingSystem", config.operatingSystem());
        HttpResponse<String> response = sendJson(
                API_PREFIX + "/servers",
                config.enrollmentToken(),
                body);
        requireSuccess(response, "server registration");

        JsonNode responseBody = objectMapper.readTree(response.body());
        JsonNode token = responseBody == null ? null : responseBody.get("agentToken");
        if (token == null || !token.isTextual() || token.asText().isBlank()) {
            throw new IOException("The registration response did not contain an agent token.");
        }
        return token.asText();
    }

    void sendMetrics(String agentToken, HostMetrics metrics) throws IOException, InterruptedException {
        Map<String, Object> body = Map.of(
                "cpuUsage", metrics.cpuUsage(),
                "memoryUsage", metrics.memoryUsage(),
                "diskUsage", metrics.diskUsage(),
                "recordedAt", Instant.now().toString());
        HttpResponse<String> response = sendJson(
                API_PREFIX + "/metrics",
                agentToken,
                body);
        requireSuccess(response, "metric ingestion");
    }

    void sendProcesses(String agentToken, List<AgentProcess> processes) throws IOException, InterruptedException {
        HttpResponse<String> response = sendJson(
                API_PREFIX + "/processes",
                agentToken,
                Map.of("processes", processes));
        requireSuccess(response, "process snapshot ingestion");
    }

    void sendLogs(String agentToken, List<AgentLog> logs) throws IOException, InterruptedException {
        for (int offset = 0; offset < logs.size(); offset += 100) {
            List<AgentLog> batch = logs.subList(offset, Math.min(offset + 100, logs.size()));
            HttpResponse<String> response = sendJson(
                    API_PREFIX + "/logs",
                    agentToken,
                    Map.of("logs", batch));
            requireSuccess(response, "activity log ingestion");
        }
    }

    private HttpResponse<String> sendJson(String path, String token, Object body)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(endpoint(path))
                .timeout(Duration.ofSeconds(15))
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)))
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private URI endpoint(String path) {
        String baseUrl = config.apiBaseUrl().toString().replaceAll("/+$", "");
        return URI.create(baseUrl + path);
    }

    private static void requireSuccess(HttpResponse<String> response, String operation) throws IOException {
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("Collector API " + operation + " failed with HTTP " + response.statusCode() + ".");
        }
    }
}
