package com.wodedianshi.tv;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Conservative recognition of already-resolved Migu HLS routes.
 *
 * <p>This does not create an endpoint, sign a URL, or unlock paid content. It
 * only recognizes a Migu CDN URL that already carries a numeric ProgramID and
 * adds the provider's public seven-day catch-up declaration to that exact
 * source. Playback remains subject to the URL's own validity and account rights.</p>
 */
public final class MiguReplayPolicy {
    public static final String CATCHUP_MODE = "append";
    public static final String CATCHUP_SOURCE =
            "?playbackbegin=${(b)yyyyMMddHHmmss}&playbackend=${(e)yyyyMMddHHmmss}";
    public static final String DEFAULT_RETENTION_DAYS = "7";

    public static final class Attributes {
        public final String catchup;
        public final String catchupSource;
        public final String catchupDays;
        public final String catchupCorrection;
        /** Original channel identity; never replace it with a Migu ProgramID. */
        public final String tvgId;
        public final String tvgName;
        /** Provider-scoped replay/EPG identity stored on the exact backup source. */
        public final String replayTvgId;
        public final String programId;
        public final boolean autoEnabled;

        private Attributes(String catchup, String catchupSource, String catchupDays,
                String catchupCorrection, String tvgId, String tvgName,
                String replayTvgId, String programId, boolean autoEnabled) {
            this.catchup = clean(catchup);
            this.catchupSource = clean(catchupSource);
            this.catchupDays = clean(catchupDays);
            this.catchupCorrection = clean(catchupCorrection);
            this.tvgId = clean(tvgId);
            this.tvgName = clean(tvgName);
            this.replayTvgId = clean(replayTvgId);
            this.programId = clean(programId);
            this.autoEnabled = autoEnabled;
        }
    }

    private MiguReplayPolicy() {}

    /**
     * Extract the provider's EPG program ID only from a real Migu CDN host.
     * Arbitrary hosts, lookalike domains and generic numeric query keys fail closed.
     */
    public static String programIdFromUrl(String value) {
        String input = clean(value);
        if (input.isEmpty()) return "";
        try {
            URI uri = new URI(input);
            String scheme = uri.getScheme();
            if (!uri.isAbsolute() || uri.getHost() == null
                    || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    || !isMiguCdnHost(uri.getHost())) return "";
            String query = uri.getRawQuery();
            if (query == null || query.isEmpty()) return "";
            for (String pair : query.split("&")) {
                int equals = pair.indexOf('=');
                if (equals <= 0) continue;
                String key = decode(pair.substring(0, equals));
                if (!"programid".equalsIgnoreCase(key)) continue;
                String id = decode(pair.substring(equals + 1)).trim();
                return id.matches("[0-9]{3,20}") ? id : "";
            }
        } catch (Exception ignored) {
            return "";
        }
        return "";
    }

    /**
     * Stable fallback owner for an already verified Migu ProgramID route whose
     * older catalogue snapshot did not retain its original playlist provenance.
     * This identifies the provider route, not a user playlist or entitlement.
     */
    public static String replayOwnerId(String value) {
        String programId = programIdFromUrl(value);
        return programId.isEmpty() ? "" : "migu-program:" + programId;
    }

    /** Shared saved-source filter used by the dedicated Migu refresh pass. */
    public static boolean isEligibleForMiguReplayRefresh(String url, boolean replayMiguOnly) {
        return !replayMiguOnly || !programIdFromUrl(url).isEmpty();
    }

    public static boolean isMiguCdnHost(String value) {
        String host = clean(value).toLowerCase(Locale.ROOT);
        return host.equals("miguvideo.com") || host.endsWith(".miguvideo.com")
                || host.equals("migucloud.com") || host.endsWith(".migucloud.com");
    }

    /**
     * Automatically enables the known Migu catch-up contract only when the
     * route is China-scoped, has a provider ProgramID, and has no explicit
     * user catch-up decision/template. Explicit "none" and third-party modes
     * are never overwritten.
     */
    public static Attributes withDefaults(String url, String sourceScope,
            String catchup, String catchupSource, String catchupDays,
            String catchupCorrection, String tvgId, String tvgName) {
        String mode = clean(catchup);
        String template = clean(catchupSource);
        String days = clean(catchupDays);
        String correction = clean(catchupCorrection);
        String providerId = clean(tvgId);
        String displayName = clean(tvgName);
        String programId = programIdFromUrl(url);

        boolean eligible = "china".equalsIgnoreCase(clean(sourceScope))
                && !programId.isEmpty();
        boolean miguDefaultEligible = mode.isEmpty()
                || "shift".equalsIgnoreCase(mode)
                || ("append".equalsIgnoreCase(mode) && template.isEmpty());
        if (!eligible || "none".equalsIgnoreCase(mode)
                || !miguDefaultEligible || !template.isEmpty()) {
            return new Attributes(mode, template, days, correction, tvgId,
                    displayName, providerId, programId, false);
        }

        // Migu expects Beijing wall-clock playbackbegin/playbackend values.
        // A generic shift template that emits utc/lutc is not the Migu wire format;
        // translate an untemplated shift to Migu's exact provider parameters.
        // Preserve the original channel TVG identity for cross-feed merging.
        // The synthetic fallback belongs only to this exact source's replay
        // metadata, never to the canonical channel's identity.
        if (providerId.isEmpty()) providerId = "migu:" + programId;
        if (days.isEmpty()) days = DEFAULT_RETENTION_DAYS;
        return new Attributes(CATCHUP_MODE, CATCHUP_SOURCE, days, correction,
                tvgId, displayName, providerId, programId, true);
    }

    public static boolean isMiguReplayRoute(String url,
            com.wodedianshi.tv.db.RoomCatalogueWriter.SourceReplayMetadata metadata) {
        return metadata != null && !programIdFromUrl(url).isEmpty()
                && CATCHUP_MODE.equalsIgnoreCase(clean(metadata.catchup))
                && CATCHUP_SOURCE.equals(clean(metadata.catchupSource))
                && !clean(metadata.tvgId).isEmpty();
    }

    private static String decode(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8.name());
        } catch (Exception ignored) {
            return value;
        }
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
