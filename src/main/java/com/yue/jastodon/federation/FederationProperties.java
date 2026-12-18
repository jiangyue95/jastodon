package com.yue.jastodon.federation;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.io.Resource;

import java.net.URI;
import java.util.Optional;
import java.util.UUID;

@ConfigurationProperties(prefix = "jastodon.federation")
public record FederationProperties(String username, URI baseUrl, Resource privateKeyLocation) {
    public FederationProperties {
        if (username == null || !username.matches("[a-z0-9_]+")) {
            throw new IllegalArgumentException(
                    "jastodon.federation.username must be lowercase letters, digits or underscores");
        }

        if (baseUrl == null || !isOrigin(baseUrl)) {
            throw new IllegalArgumentException(
                    "jastodon.federation.base-url must be an http(s) origin with no path, e.g. https://example.com");
        }

        if (privateKeyLocation == null) {
            throw new IllegalArgumentException(
                    "jastodon.federation.private-key-location must be set to the location of the private key");
        }
    }

    public String acct() {
        return username + "@" + baseUrl.getHost();
    }

    public URI actorId() {
        return URI.create(baseUrl + "/users/" + username);
    }

    public URI inbox() {
        return URI.create(actorId() + "/inbox");
    }

    public URI outbox() {
        return URI.create(actorId() + "/outbox");
    }

    public URI keyId() {
        return URI.create(actorId() + "#main-key");
    }

    public URI noteId(UUID id) {
        if (id == null) {
            throw new IllegalArgumentException("Note id must not be null");
        }
        return URI.create(statusesPrefix() + id);
    }

    public Optional<UUID> noteUuid(URI noteUri) {
        if (noteUri == null) {
            throw new IllegalArgumentException("Note URI must not be null");
        }
        String url = noteUri.toString();
        String prefix = statusesPrefix();
        if (!url.startsWith(prefix)) {
            return Optional.empty();
        }
        String rest = url.substring(prefix.length());
        UUID id;
        try {
            id = UUID.fromString(rest);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        if (!id.toString().equals(rest)) {
            return Optional.empty();
        }
        return Optional.of(id);
    }

    private static boolean isOrigin(URI uri) {
        String scheme = uri.getScheme();
        return ("http".equals(scheme) || "https".equals(scheme))
                && uri.getHost() != null
                && uri.getRawPath().isEmpty()
                && uri.getRawQuery() == null
                && uri.getRawFragment() == null;
    }

    private String statusesPrefix() {
        return actorId() +  "/statuses/";
    }
}
