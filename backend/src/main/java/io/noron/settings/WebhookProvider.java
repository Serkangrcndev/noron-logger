package io.noron.settings;

import java.net.URI;
import java.util.Set;

public enum WebhookProvider {
    DISCORD(Set.of("discord.com", "discordapp.com"), "/api/webhooks/"),
    SLACK(Set.of("hooks.slack.com"), "/services/");

    private final Set<String> hosts;
    private final String pathPrefix;

    WebhookProvider(Set<String> hosts, String pathPrefix) {
        this.hosts = hosts;
        this.pathPrefix = pathPrefix;
    }

    public URI validateWebhookUrl(String value) {
        if (value == null || value.length() > 2048) {
            throw new IllegalArgumentException("Webhook URL 2048 karakterden uzun olamaz.");
        }

        URI uri;
        try {
            uri = URI.create(value.trim());
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Webhook URL biçimi geçersiz.");
        }

        String host = uri.getHost();
        if (!"https".equalsIgnoreCase(uri.getScheme())
                || host == null
                || !hosts.contains(host.toLowerCase(java.util.Locale.ROOT))
                || (uri.getPort() != -1 && uri.getPort() != 443)
                || uri.getUserInfo() != null
                || uri.getQuery() != null
                || uri.getFragment() != null
                || uri.getPath() == null
                || !uri.getPath().startsWith(pathPrefix)
                || uri.getPath().length() <= pathPrefix.length()) {
            throw new IllegalArgumentException("Yalnızca seçilen sağlayıcının geçerli HTTPS webhook adresleri kullanılabilir.");
        }
        return uri;
    }
}
