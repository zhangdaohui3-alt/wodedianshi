package com.wodedianshi.tv;

import java.net.URI;
import java.net.URISyntaxException;

/**
 * Validates concrete replay media endpoints before handing them to playback.
 * This deliberately does not probe the network or guarantee that a stream works.
 */
public final class ReplayEndpointPolicy {
    private ReplayEndpointPolicy() {}

    public static final int MAX_ENDPOINT_LENGTH = 8192;

    public enum Status {
        ACCEPTED,
        EMPTY,
        TOO_LONG,
        MALFORMED,
        UNSUPPORTED_SCHEME,
        MISSING_HOST,
        CREDENTIALS_FORBIDDEN
    }

    public static final class Result {
        public final Status status;
        public final String endpoint;

        private Result(Status status, String endpoint) {
            this.status = status;
            this.endpoint = endpoint;
        }

        public boolean isAccepted() {
            return status == Status.ACCEPTED;
        }
    }

    /** Accepts only absolute HTTP(S) URLs with a host and no embedded credentials. */
    public static Result validate(String rawEndpoint) {
        if (rawEndpoint == null || rawEndpoint.trim().isEmpty()) {
            return rejected(Status.EMPTY);
        }
        String endpoint = rawEndpoint.trim();
        if (endpoint.length() > MAX_ENDPOINT_LENGTH) return rejected(Status.TOO_LONG);

        final URI uri;
        try {
            uri = new URI(endpoint);
        } catch (URISyntaxException e) {
            return rejected(Status.MALFORMED);
        }
        if (!uri.isAbsolute()) return rejected(Status.UNSUPPORTED_SCHEME);
        String scheme = uri.getScheme();
        if (scheme == null || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
            return rejected(Status.UNSUPPORTED_SCHEME);
        }
        if (uri.getHost() == null || uri.getHost().trim().isEmpty()) return rejected(Status.MISSING_HOST);
        if (uri.getUserInfo() != null) return rejected(Status.CREDENTIALS_FORBIDDEN);
        return new Result(Status.ACCEPTED, endpoint);
    }

    private static Result rejected(Status status) {
        return new Result(status, "");
    }
}
