package com.wodedianshi.tv.core.domain;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Objects;

/** One playable candidate belonging to a logical channel. */
public final class StreamSource {
    private final String id;
    private final URI uri;
    private final int priority;

    public StreamSource(String id, String url, int priority) {
        Objects.requireNonNull(id, "source id");
        Objects.requireNonNull(url, "source url");
        String normalizedId = id.trim();
        if (normalizedId.isEmpty()) throw new IllegalArgumentException("Source id is empty");
        if (priority < 0) throw new IllegalArgumentException("Priority cannot be negative");
        try {
            URI parsed = new URI(url.trim()).normalize();
            String scheme = parsed.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("http")
                    || scheme.equalsIgnoreCase("https") || scheme.equalsIgnoreCase("rtsp"))) {
                throw new IllegalArgumentException("Only HTTP(S) and RTSP stream URLs are supported");
            }
            if (parsed.getHost() == null) throw new IllegalArgumentException("Stream URL has no host");
            this.uri = parsed;
        } catch (URISyntaxException exception) {
            throw new IllegalArgumentException("Invalid stream URL", exception);
        }
        this.id = normalizedId;
        this.priority = priority;
    }

    public String id() { return id; }
    public URI uri() { return uri; }
    public int priority() { return priority; }

    /** Canonical identity used to prevent the same URL being added twice. */
    public String canonicalKey() {
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        int port = uri.getPort();
        boolean defaultPort = (scheme.equals("http") && port == 80)
                || (scheme.equals("https") && port == 443);
        String path = uri.getRawPath() == null ? "" : uri.getRawPath();
        String query = uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery();
        return scheme + "://" + host + (port < 0 || defaultPort ? "" : ":" + port) + path + query;
    }
}
