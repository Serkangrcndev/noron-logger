package io.noron.collector.agent;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

final class WindowsActivityCollector {

    private static final System.Logger LOGGER = System.getLogger(WindowsActivityCollector.class.getName());

    private static final String PROCESS_SCRIPT = """
            $ErrorActionPreference = 'Stop'
            [Console]::OutputEncoding = [System.Text.Encoding]::UTF8
            $items = @(Get-Process | Sort-Object Id | Select-Object -First 1000 `
              @{Name='processId';Expression={$_.Id}},
              @{Name='processName';Expression={$_.ProcessName}},
              @{Name='cpuSeconds';Expression={try { [double]$_.CPU } catch { 0.0 }}},
              @{Name='memoryBytes';Expression={try { [long]$_.WorkingSet64 } catch { 0 }}},
              @{Name='startedAt';Expression={try { $_.StartTime.ToUniversalTime().ToString('o') } catch { $null }}})
            ConvertTo-Json -InputObject $items -Compress
            """;

    private static final String NETWORK_SCRIPT = """
            $ErrorActionPreference = 'Stop'
            [Console]::OutputEncoding = [System.Text.Encoding]::UTF8
            $items = @(Get-NetTCPConnection -State Established |
              Where-Object { $_.RemoteAddress -notin @('0.0.0.0', '::', '127.0.0.1', '::1') } |
              Select-Object -First 1000 @{Name='processId';Expression={[int]$_.OwningProcess}},
              @{Name='remoteAddress';Expression={$_.RemoteAddress}},
              @{Name='remotePort';Expression={[int]$_.RemotePort}})
            ConvertTo-Json -InputObject $items -Compress
            """;

    private static final String WINDOWS_EVENT_SCRIPT = """
            $ErrorActionPreference = 'Stop'
            [Console]::OutputEncoding = [System.Text.Encoding]::UTF8
            $cutoff = (Get-Date).AddMinutes(-2)
            $items = @(
              foreach ($logName in @('System', 'Application')) {
                Get-WinEvent -FilterHashtable @{LogName=$logName; StartTime=$cutoff; Level=@(1,2,3)} `
                  -MaxEvents 100 -ErrorAction SilentlyContinue |
                  ForEach-Object {
                    [PSCustomObject]@{
                      logName = $logName
                      recordId = [string]$_.RecordId
                      eventId = [int]$_.Id
                      provider = [string]$_.ProviderName
                      level = [int]$_.Level
                      createdAt = $_.TimeCreated.ToUniversalTime().ToString('o')
                    }
                  }
              }
            ) | Sort-Object createdAt -Descending | Select-Object -First 100
            ConvertTo-Json -InputObject $items -Compress
            """;

    private static final long WINDOWS_EVENT_SCAN_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(30);
    private static final int MAX_TRACKED_WINDOWS_EVENTS = 2_000;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Map<Long, Double> previousCpuSeconds = new HashMap<>();
    private final Map<Long, String> previousProcesses = new HashMap<>();
    private final Set<String> previousConnections = new HashSet<>();
    private final Set<String> previousWindowsEvents = new LinkedHashSet<>();
    private final Set<Path> knownDownloads = new HashSet<>();
    private final Map<Path, FileState> pendingDownloads = new HashMap<>();
    private final Path downloadsDirectory = Path.of(System.getProperty("user.home"), "Downloads");
    private long previousSampleNanos;
    private long previousWindowsEventScanNanos;
    private boolean networkInitialized;

    WindowsActivityCollector() throws IOException {
        if (Files.isDirectory(downloadsDirectory)) {
            try (var files = Files.list(downloadsDirectory)) {
                files.forEach(knownDownloads::add);
            }
        }
    }

    ActivitySnapshot collect() throws IOException, InterruptedException {
        long nowNanos = System.nanoTime();
        double elapsedSeconds = previousSampleNanos == 0 ? 0
                : Math.max(0.001, (nowNanos - previousSampleNanos) / 1_000_000_000.0);
        previousSampleNanos = nowNanos;
        List<AgentLog> logs = new ArrayList<>();
        List<AgentProcess> processes = collectProcesses(elapsedSeconds, logs);
        try {
            collectConnections(processes, logs);
        } catch (IOException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "TCP connections could not be collected: {0}", exception.getMessage());
        }
        try {
            collectDownloads(logs);
        } catch (IOException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "Downloads could not be inspected: {0}", exception.getMessage());
        }
        try {
            collectWindowsEvents(logs);
        } catch (IOException | InterruptedException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "Windows events could not be collected: {0}", exception.getMessage());
            if (exception instanceof InterruptedException) Thread.currentThread().interrupt();
        }
        return new ActivitySnapshot(processes, logs);
    }

    private List<AgentProcess> collectProcesses(double elapsedSeconds, List<AgentLog> logs)
            throws IOException, InterruptedException {
        JsonNode rows = jsonArray(runPowerShell(PROCESS_SCRIPT));
        Map<Long, String> currentProcesses = new HashMap<>();
        Map<Long, Double> currentCpuSeconds = new HashMap<>();
        List<AgentProcess> processes = new ArrayList<>();
        int cpuCount = Math.max(1, Runtime.getRuntime().availableProcessors());

        for (JsonNode row : rows) {
            long id = row.path("processId").asLong();
            if (id <= 0) continue;
            String name = row.path("processName").asText("unknown");
            double cpuSeconds = row.path("cpuSeconds").asDouble(0);
            double cpuUsage = 0;
            Double previousCpu = previousCpuSeconds.get(id);
            if (previousCpu != null && elapsedSeconds > 0) {
                cpuUsage = Math.max(0, Math.min(100,
                        (cpuSeconds - previousCpu) / elapsedSeconds / cpuCount * 100));
            }
            JsonNode startedAt = row.get("startedAt");
            String start = startedAt == null || !startedAt.isTextual() ? null : parseInstant(startedAt.asText());
            processes.add(new AgentProcess(id, name, cpuUsage, row.path("memoryBytes").asLong(), start));
            currentProcesses.put(id, name);
            currentCpuSeconds.put(id, cpuSeconds);

            if (!previousProcesses.isEmpty() && !previousProcesses.containsKey(id) && !isCollectorHelper(name)) {
                logs.add(log("process", name, "Süreç başladı: " + name + " (PID " + id + ")"));
            }
        }

        if (!previousProcesses.isEmpty()) {
            previousProcesses.forEach((id, name) -> {
                if (!currentProcesses.containsKey(id) && !isCollectorHelper(name)) {
                    logs.add(log("process", name, "Süreç kapandı: " + name + " (PID " + id + ")"));
                }
            });
        }
        previousProcesses.clear();
        previousProcesses.putAll(currentProcesses);
        previousCpuSeconds.clear();
        previousCpuSeconds.putAll(currentCpuSeconds);
        return processes;
    }

    private void collectConnections(List<AgentProcess> processes, List<AgentLog> logs)
            throws IOException, InterruptedException {
        Map<Long, String> processNames = new HashMap<>();
        processes.forEach(process -> processNames.put(process.processId(), process.processName()));
        Set<String> currentConnections = new HashSet<>();
        for (JsonNode row : jsonArray(runPowerShell(NETWORK_SCRIPT))) {
            long id = row.path("processId").asLong();
            String name = processNames.get(id);
            if (name == null) continue;
            String address = row.path("remoteAddress").asText();
            int port = row.path("remotePort").asInt();
            String key = id + "|" + address + "|" + port;
            currentConnections.add(key);
            if (networkInitialized && !previousConnections.contains(key) && logs.size() < 100) {
                logs.add(log("network", name,
                        "Yeni TCP bağlantısı: " + address + ":" + port + " (PID " + id + ")"));
            }
        }
        previousConnections.clear();
        previousConnections.addAll(currentConnections);
        networkInitialized = true;
    }

    private void collectDownloads(List<AgentLog> logs) throws IOException {
        if (!Files.isDirectory(downloadsDirectory)) return;
        try (var files = Files.list(downloadsDirectory)) {
            files.filter(Files::isRegularFile).filter(path -> !knownDownloads.contains(path))
                    .forEach(path -> pendingDownloads.putIfAbsent(path, new FileState(-1, 0)));
        }
        for (Path path : new ArrayList<>(pendingDownloads.keySet())) {
            if (!Files.isRegularFile(path)) {
                pendingDownloads.remove(path);
                knownDownloads.add(path);
                continue;
            }
            long size = Files.size(path);
            FileState previous = pendingDownloads.get(path);
            if (previous.size() != size) {
                pendingDownloads.put(path, new FileState(size, 0));
                continue;
            }
            if (previous.stableChecks() < 1) {
                pendingDownloads.put(path, new FileState(size, previous.stableChecks() + 1));
                continue;
            }
            String sourceHost = readDownloadSourceHost(path);
            if (sourceHost != null && logs.size() < 100) {
                logs.add(log("download", "Bilinmiyor",
                        "İndirilen dosya: " + path.getFileName() + " (" + size + " bayt), kaynak: " + sourceHost));
            }
            knownDownloads.add(path);
            pendingDownloads.remove(path);
        }
    }

    private void collectWindowsEvents(List<AgentLog> logs) throws IOException, InterruptedException {
        long nowNanos = System.nanoTime();
        if (previousWindowsEventScanNanos != 0
                && nowNanos - previousWindowsEventScanNanos < WINDOWS_EVENT_SCAN_INTERVAL_NANOS) {
            return;
        }
        previousWindowsEventScanNanos = nowNanos;

        JsonNode rows = jsonArray(runPowerShell(WINDOWS_EVENT_SCRIPT));
        for (JsonNode row : rows) {
            String logName = row.path("logName").asText();
            String recordId = row.path("recordId").asText();
            if (recordId.isBlank() || !previousWindowsEvents.add(logName + "|" + recordId)) continue;
            AgentLog event = toWindowsEventLog(row);
            if (event != null && logs.size() < 100) logs.add(event);
        }
        while (previousWindowsEvents.size() > MAX_TRACKED_WINDOWS_EVENTS) {
            previousWindowsEvents.remove(previousWindowsEvents.iterator().next());
        }
    }

    static AgentLog toWindowsEventLog(JsonNode row) {
        String logName = row.path("logName").asText();
        if (!"System".equals(logName) && !"Application".equals(logName)) return null;

        int eventId = row.path("eventId").asInt(-1);
        String provider = row.path("provider").asText("").trim();
        int eventLevel = row.path("level").asInt(-1);
        if (eventId < 0 || provider.isBlank()) return null;

        String level = switch (eventLevel) {
            case 1 -> "FATAL";
            case 2 -> "ERROR";
            case 3 -> "WARN";
            default -> null;
        };
        if (level == null) return null;

        if (provider.length() > 180) provider = provider.substring(0, 180);
        String occurredAt = parseInstant(row.path("createdAt").asText(""));
        String message = "Windows " + logName + " event " + eventId + " (" + level + ").";
        return new AgentLog(level, message, provider, occurredAt, "windows-event");
    }

    private static String readDownloadSourceHost(Path file) {
        Path zoneIdentifier = file.resolveSibling(file.getFileName() + ":Zone.Identifier");
        try {
            for (String line : Files.readAllLines(zoneIdentifier, StandardCharsets.UTF_8)) {
                if (line.startsWith("HostUrl=") || line.startsWith("ReferrerUrl=")) {
                    String value = line.substring(line.indexOf('=') + 1);
                    String host = java.net.URI.create(value).getHost();
                    if (host != null && !host.isBlank()) return host;
                }
            }
        } catch (IOException | IllegalArgumentException ignored) {
            return null;
        }
        return null;
    }

    private static String runPowerShell(String script) throws IOException, InterruptedException {
        String encoded = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
        Process process = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive",
                "-EncodedCommand", encoded).start();
        CompletableFuture<byte[]> output = readAsync(process.getInputStream());
        CompletableFuture<byte[]> errorOutput = readAsync(process.getErrorStream());
        if (!process.waitFor(20, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IOException("PowerShell activity collection timed out.");
        }
        byte[] bytes;
        try {
            bytes = output.join();
            errorOutput.join();
        } catch (java.util.concurrent.CompletionException exception) {
            throw new IOException("Could not read PowerShell activity output.", exception);
        }
        if (process.exitValue() != 0) throw new IOException("PowerShell activity collection returned a non-zero exit code.");
        return new String(bytes, StandardCharsets.UTF_8).trim();
    }

    private static CompletableFuture<byte[]> readAsync(InputStream stream) {
        return CompletableFuture.supplyAsync(() -> {
            try (stream; ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                stream.transferTo(bytes);
                return bytes.toByteArray();
            } catch (IOException exception) {
                throw new java.io.UncheckedIOException(exception);
            }
        });
    }

    private JsonNode jsonArray(String json) throws IOException {
        if (json.isBlank()) return objectMapper.createArrayNode();
        JsonNode node = objectMapper.readTree(json);
        if (node == null || node.isNull()) return objectMapper.createArrayNode();
        return node.isArray() ? node : objectMapper.createArrayNode().add(node);
    }

    private static String parseInstant(String value) {
        try {
            return Instant.parse(value).toString();
        } catch (java.time.format.DateTimeParseException exception) {
            return null;
        }
    }

    private static AgentLog log(String source, String serviceName, String message) {
        return new AgentLog("INFO", message, serviceName, Instant.now().toString(), source);
    }

    private static boolean isCollectorHelper(String processName) {
        return "powershell".equalsIgnoreCase(processName) || "conhost".equalsIgnoreCase(processName);
    }

    record ActivitySnapshot(List<AgentProcess> processes, List<AgentLog> logs) {
    }

    private record FileState(long size, int stableChecks) {
    }
}
