package io.noron.collector.agent;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class CollectorAgent {

    private static final System.Logger LOGGER = System.getLogger(CollectorAgent.class.getName());

    private final AgentConfig config;
    private final CollectorApiClient apiClient;
    private final HostMetricsCollector metricsCollector;
    private WindowsActivityCollector activityCollector;

    CollectorAgent(AgentConfig config, CollectorApiClient apiClient, HostMetricsCollector metricsCollector) {
        this.config = config;
        this.apiClient = apiClient;
        this.metricsCollector = metricsCollector;
    }

    public static void main(String[] args) {
        try {
            AgentConfig config = AgentConfig.fromEnvironment(System.getenv());
            if (args.length == 1 && "--register-only".equals(args[0])) {
                registerOnly(config, new CollectorApiClient(config));
            } else if (args.length == 0) {
                CollectorAgent agent = new CollectorAgent(
                        config,
                        new CollectorApiClient(config),
                        new HostMetricsCollector());
                agent.start();
            } else {
                throw new IllegalArgumentException("Supported option: --register-only.");
            }
        } catch (IOException | IllegalArgumentException | IllegalStateException exception) {
            System.err.println("Nöron Collector Agent could not start: " + exception.getMessage());
            System.exit(1);
        }
    }

    static void registerOnly(AgentConfig config, CollectorApiClient apiClient) throws IOException {
        loadOrEnroll(config, apiClient);
    }

    void start() throws IOException {
        String agentToken = loadOrEnroll(config, apiClient);
        if (System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows")) {
            activityCollector = new WindowsActivityCollector();
        }
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "noron-collector");
            thread.setDaemon(false);
            return thread;
        });
        Runtime.getRuntime().addShutdownHook(new Thread(scheduler::shutdownNow, "noron-collector-shutdown"));

        Runnable collection = () -> collectAndSend(agentToken, scheduler);
        collection.run();
        scheduler.scheduleAtFixedRate(
                collection,
                config.intervalSeconds(),
                config.intervalSeconds(),
                TimeUnit.SECONDS);
        LOGGER.log(System.Logger.Level.INFO, "Collector started for {0}; interval is {1} seconds.",
                config.hostname(), config.intervalSeconds());
    }

    private static String loadOrEnroll(AgentConfig config, CollectorApiClient apiClient) throws IOException {
        Path tokenFile = config.tokenFile();
        String savedToken = AgentTokenStore.read(tokenFile);
        if (savedToken != null) {
            return savedToken;
        }
        if (config.enrollmentToken().isBlank()) {
            throw new IllegalArgumentException(
                    "Set NORON_ENROLLMENT_TOKEN for first-time registration or provide an existing token file.");
        }

        try {
            String agentToken = apiClient.register();
            AgentTokenStore.write(tokenFile, agentToken);
            LOGGER.log(System.Logger.Level.INFO, "Collector registered as {0}; token saved to {1}.",
                    config.hostname(), tokenFile);
            return agentToken;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("Collector registration was interrupted.", exception);
        }
    }

    private void collectAndSend(String agentToken, ScheduledExecutorService scheduler) {
        try {
            HostMetrics metrics = metricsCollector.collect();
            apiClient.sendMetrics(agentToken, metrics);
            if (activityCollector != null) {
                WindowsActivityCollector.ActivitySnapshot snapshot = activityCollector.collect();
                apiClient.sendProcesses(agentToken, snapshot.processes());
                if (!snapshot.logs().isEmpty()) apiClient.sendLogs(agentToken, snapshot.logs());
            }
            LOGGER.log(System.Logger.Level.INFO, "Host metrics sent for {0}.", config.hostname());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            scheduler.shutdownNow();
        } catch (IOException | RuntimeException exception) {
            LOGGER.log(System.Logger.Level.ERROR, "Collector cycle failed: {0}", exception.getMessage());
        }
    }
}
