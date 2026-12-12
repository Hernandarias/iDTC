package com.idtc.backend.integration.zotero;

import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.integrations.zotero")
public record ZoteroProperties(boolean enabled, String clientKey, String clientSecret, String callbackUrl) {
    public boolean available() {
        if (
            !enabled ||
            clientKey == null ||
            clientKey.isBlank() ||
            clientSecret == null ||
            clientSecret.isBlank() ||
            callbackUrl == null
        ) {
            return false;
        }
        try {
            URI uri = URI.create(callbackUrl);
            boolean secure = "https".equals(uri.getScheme());
            boolean local =
                "http".equals(uri.getScheme()) &&
                ("localhost".equals(uri.getHost()) || "127.0.0.1".equals(uri.getHost()));
            return (
                (secure || local) &&
                uri.getHost() != null &&
                uri.getUserInfo() == null &&
                uri.getFragment() == null &&
                uri.getQuery() == null
            );
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }
}
