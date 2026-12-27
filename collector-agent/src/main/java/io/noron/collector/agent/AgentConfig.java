package io.noron.collector.agent;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

public record AgentConfig(
        URI apiBaseUrl,
        String enrollmentToken,
        Path tokenFile,
        String hostname,
        String operatingSystem,
        long intervalSeconds) {

    public static AgentConfig fromEnvironment(Map<String, String> environment) throws IOException {
        URI apiBaseUrl = parseApiBaseUrl(environmentValue(
                environment, "NORON_API_URL", "NEXMON_API_URL", "http://127.0.0.1:5173"));
        String configuredHostname = environmentValue(environment, "NORON_HOSTNAME", "NEXMON_HOSTNAME", null);
        String hostname = configuredHostname == null || configuredHostname.isBlank()
                ? InetAddress.getLocalHost().getHostName()
                : configuredHostname.trim();
        if (hostname.isBlank() || hostname.length() > 255) {
            throw new IllegalArgumentException("NORON_HOSTNAME must be between 1 and 255 characters.");
        }

        String osName = System.getProperty("os.name", "Unknown");
        String osVersion = System.getProperty("os.version", "");
        String operatingSystem = (osName + " " + osVersion).trim();
        if (operatingSystem.length() > 120) {
            operatingSystem = operatingSystem.substring(0, 120);
        }

        long intervalSeconds = parseInterval(environmentValue(
                environment, "NORON_COLLECTION_INTERVAL_SECONDS", "NEXMON_COLLECTION_INTERVAL_SECONDS", null));
        String tokenPath = environmentValue(environment, "NORON_AGENT_TOKEN_FILE", "NEXMON_AGENT_TOKEN_FILE", null);
        Path tokenFile = tokenPath == null || tokenPath.isBlank()
                ? defaultTokenFile()
                : Path.of(tokenPath).toAbsolutePath().normalize();
        String enrollmentToken = environmentValue(environment, "NORON_ENROLLMENT_TOKEN", "NEXMON_ENROLLMENT_TOKEN", null);

        return new AgentConfig(
                apiBaseUrl,
                enrollmentToken == null ? "" : enrollmentToken.trim(),
                tokenFile,
                hostname,
                operatingSystem,
                intervalSeconds);
    }

    private static String environmentValue(
            Map<String, String> environment,
            String currentName,
            String legacyName,
            String defaultValue) {
        String value = environment.get(currentName);
        if (value == null || value.isBlank()) {
            value = environment.get(legacyName);
        }
        return value == null || value.isBlank() ? defaultValue : value;
    }

    private static Path defaultTokenFile() {
        Path home = Path.of(System.getProperty("user.home"));
        Path currentPath = home.resolve(".noron").resolve("agent-token");
        Path legacyPath = home.resolve(".nexmon").resolve("agent-token");
        return !Files.exists(currentPath) && Files.exists(legacyPath)
                ? legacyPath
                : currentPath;
    }

    private static URI parseApiBaseUrl(String value) {
        URI uri;
        try {
            uri = URI.create(value.trim());
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("NORON_API_URL must be a valid HTTP(S) URL.", exception);
        }
        String scheme = uri.getScheme();
        String host = uri.getHost();
        boolean secure = "https".equalsIgnoreCase(scheme);
        boolean localHttp = "http".equalsIgnoreCase(scheme)
                && host != null
                && (host.equalsIgnoreCase("localhost")
                    || host.equals("127.0.0.1")
                    || host.equals("::1"));
        if (host == null
                || (!secure && !localHttp)
                || uri.getUserInfo() != null
                || uri.getQuery() != null
                || uri.getFragment() != null) {
            throw new IllegalArgumentException(
                    "NORON_API_URL must use HTTPS; HTTP is allowed only for localhost.");
        }
        return uri;
    }

    private static long parseInterval(String value) {
        if (value == null || value.isBlank()) {
            return 5;
        }
        try {
            long seconds = Long.parseLong(value.trim());
            if (seconds < 5 || seconds > 3600) {
                throw new IllegalArgumentException(
                        "NORON_COLLECTION_INTERVAL_SECONDS must be between 5 and 3600.");
            }
            return seconds;
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(
                    "NORON_COLLECTION_INTERVAL_SECONDS must be a whole number.", exception);
        }
    }
}
