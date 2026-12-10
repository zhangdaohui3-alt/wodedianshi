package com.wodedianshi.tv;

import java.net.URI;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves only the explicit M3U catchup-source forms documented by IPTV Simple:
 * default (complete URL) and append (query appended to the live URL).
 * It never invents a provider URL or guesses unsupported modes.
 */
public final class M3uCatchupTemplatePolicy {
    private static final int MAX_ENDPOINT_LENGTH = 8192;
    private static final Pattern DURATION_DIVISOR = Pattern.compile("\\{duration:([0-9]{1,6})\\}");
    private static final Pattern OFFSET_DIVISOR = Pattern.compile("\\{offset:([0-9]{1,6})\\}");
    private static final Pattern FORMATTED_TIME = Pattern.compile("\\{(utc|utcend|lutc):([YmdHMS-]{1,32})\\}");
    // Dollar-prefixed SimpleDateFormat syntax used by some China carrier M3U feeds.
    private static final Pattern DOLLAR_FORMATTED_TIME =
            Pattern.compile("\\$\\{(utc|utcend|lutc):([yMdHms]{1,32})\\}");
    private static final Pattern FORMATTED_ALIAS = Pattern.compile("\\$\\{(start|end|now|timestamp):([YyMdHmsS-]{1,32})\\}");
    private static final Pattern FORMATTED_BOUNDS = Pattern.compile("(?i)\\$\\{\\((b|e)\\)([yMdHms]{1,32})(?:(?::(utc))|(?:\\|(utc)))?\\}");

    public enum Status { RESOLVED, INVALID_INPUT, UNSUPPORTED_MODE, MISSING_TEMPLATE, INVALID_ENDPOINT }
    public static final class Result {
        public final Status status;
        public final String endpoint;
        private Result(Status status, String endpoint) { this.status = status; this.endpoint = endpoint; }
        public boolean isResolved() { return status == Status.RESOLVED; }
    }

    private M3uCatchupTemplatePolicy() {}

    public static Result resolve(String liveUrl, String mode, String template,
            ReplayRequestPolicy.Request request) {
        String live = clean(liveUrl), catchupMode = clean(mode).toLowerCase(Locale.ROOT);
        String source = clean(template);
        if (request == null || !request.isReady() || live.isEmpty()) return result(Status.INVALID_INPUT, "");
        // Kodi IPTV Simple's "shift" mode is a defined shorthand for the
        // standard UTC start/current-time query. It needs no provider template.
        if ("shift".equals(catchupMode)) {
            if (!source.isEmpty()) return result(Status.INVALID_INPUT, "");
            source = "?utc={utc}&lutc={lutc}";
            catchupMode = "append";
        }
        if (isFlussonicMode(catchupMode)) {
            String endpoint = buildFlussonicEndpoint(live, catchupMode, request);
            return endpoint.isEmpty() || !isSafePlaybackEndpoint(endpoint)
                    ? result(Status.INVALID_ENDPOINT, "") : result(Status.RESOLVED, endpoint);
        }
        if (isXtreamMode(catchupMode)) {
            String endpoint = buildXtreamEndpoint(live, request);
            return endpoint.isEmpty() || !isSafePlaybackEndpoint(endpoint)
                    ? result(Status.INVALID_ENDPOINT, "") : result(Status.RESOLVED, endpoint);
        }
        if (!"default".equals(catchupMode) && !"append".equals(catchupMode))
            return result(Status.UNSUPPORTED_MODE, "");
        if (source.isEmpty()) return result(Status.MISSING_TEMPLATE, "");
        String expanded = expand(source, request, providerWallClockZone(live));
        if (expanded.isEmpty() || expanded.length() > MAX_ENDPOINT_LENGTH) return result(Status.INVALID_ENDPOINT, "");
        String endpoint;
        if ("default".equals(catchupMode)) {
            endpoint = expanded;
        } else {
            // Query parameters must be inserted before any URL fragment. A
            // fragment is client-side metadata and is never sent to the server;
            // appending after it silently turns catch-up parameters into fragment text.
            int fragmentIndex = live.indexOf('#');
            String liveBase = fragmentIndex >= 0 ? live.substring(0, fragmentIndex) : live;
            String fragment = fragmentIndex >= 0 ? live.substring(fragmentIndex) : "";
            boolean hasQuery = liveBase.indexOf('?') >= 0;
            if (expanded.startsWith("?") && hasQuery) expanded = "&" + expanded.substring(1);
            else if (expanded.startsWith("&") && !hasQuery) expanded = "?" + expanded.substring(1);
            else if (!expanded.startsWith("?") && !expanded.startsWith("&"))
                expanded = (hasQuery ? "&" : "?") + expanded;
            endpoint = liveBase + expanded + fragment;
        }
        if (endpoint.length() > MAX_ENDPOINT_LENGTH || !isSafePlaybackEndpoint(endpoint))
            return result(Status.INVALID_ENDPOINT, "");
        return result(Status.RESOLVED, endpoint);
    }

    /** True only for modes whose archive URL is defined by the provider protocol itself. */
    public static boolean supportsAutomaticMode(String mode) {
        String value = clean(mode).toLowerCase(Locale.ROOT);
        return "shift".equals(value) || "yangshipin".equals(value)
                || isFlussonicMode(value) || isXtreamMode(value);
    }

    private static boolean isFlussonicMode(String mode) {
        return "flussonic".equals(mode) || "flussonic-hls".equals(mode)
                || "flussonic-ts".equals(mode) || "fs".equals(mode);
    }

    private static boolean isXtreamMode(String mode) {
        return "xc".equals(mode) || "xtream".equals(mode) || "xstream-1".equals(mode);
    }

    /**
     * Flussonic uses a stream-relative HLS URL or an absolute UTC TS URL.
     * Replace only the final live manifest/file component; retain the origin,
     * proxy prefix, query token and fragment unchanged.
     */
    private static String buildFlussonicEndpoint(String live, String mode,
            ReplayRequestPolicy.Request request) {
        try {
            URI uri = new URI(live);
            String path = uri.getRawPath();
            if (path == null || path.isEmpty()) return "";
            int slash = path.lastIndexOf('/');
            String filename = path.substring(slash + 1);
            String lowerFilename = filename.toLowerCase(Locale.ROOT);
            if (lowerFilename.indexOf('.') >= 0
                    && !lowerFilename.endsWith(".m3u8")
                    && !lowerFilename.endsWith(".m3u")
                    && !lowerFilename.endsWith(".ts")) return "";
            boolean forcedTs = "flussonic-ts".equals(mode) || "fs".equals(mode);
            boolean forcedHls = "flussonic-hls".equals(mode);
            boolean ts = forcedTs || (!forcedHls
                    && (filename.equalsIgnoreCase("mpegts")
                    || filename.toLowerCase(Locale.ROOT).endsWith(".ts")));
            long offset = Math.max(0L,
                    (request.nowMillis - request.requestStartMillis) / 1000L);
            String replacement;
            if (ts) {
                replacement = "timeshift_abs-" + (request.requestStartMillis / 1000L) + ".ts";
            } else if (filename.equalsIgnoreCase("index.m3u8")) {
                replacement = "timeshift_rel-" + offset + ".m3u8";
            } else if (filename.toLowerCase(Locale.ROOT).endsWith(".m3u8")) {
                replacement = filename.substring(0, filename.length() - 5)
                        + "-timeshift_rel-" + offset + ".m3u8";
            } else {
                replacement = "timeshift_rel-" + offset + ".m3u8";
            }
            return withRawPath(uri, path.substring(0, slash + 1) + replacement);
        } catch (Exception invalid) {
            return "";
        }
    }

    /**
     * Xtream Codes archive URLs are derived only from the explicit /live/user/pass/id
     * route shape. Its date component is provider-local wall time, so use the
     * device timezone (the normal IPTV client convention) rather than guessing UTC.
     */
    private static String buildXtreamEndpoint(String live, ReplayRequestPolicy.Request request) {
        try {
            URI uri = new URI(live);
            String path = uri.getRawPath();
            if (path == null) return "";
            int marker = path.indexOf("/live/");
            String prefix = marker >= 0 ? path.substring(0, marker) : "";
            String route = marker >= 0 ? path.substring(marker + 6)
                    : (path.startsWith("/") ? path.substring(1) : path);
            String[] parts = route.split("/", -1);
            if (parts.length != 3 || parts[0].isEmpty() || parts[1].isEmpty()
                    || parts[2].isEmpty()) return "";
            String stream = parts[2];
            String extension;
            String streamId;
            String lowerStream = stream.toLowerCase(Locale.ROOT);
            if (lowerStream.endsWith(".m3u8")) {
                extension = ".m3u8";
                streamId = stream.substring(0, stream.length() - 5);
            } else if (lowerStream.endsWith(".m3u")) {
                extension = ".m3u";
                streamId = stream.substring(0, stream.length() - 4);
            } else if (lowerStream.endsWith(".ts")) {
                extension = ".ts";
                streamId = stream.substring(0, stream.length() - 3);
            } else if (stream.indexOf('.') < 0) {
                extension = ".ts";
                streamId = stream;
            } else {
                return "";
            }
            if (streamId.isEmpty()) return "";
            long durationMillis = request.requestEndMillis - request.requestStartMillis;
            long durationMinutes = Math.max(1L, durationMillis / 60000L);
            SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd:HH-mm", Locale.ROOT);
            format.setTimeZone(TimeZone.getDefault());
            String localStart = format.format(new Date(request.requestStartMillis));
            String archivePath = prefix + "/timeshift/" + parts[0] + "/" + parts[1]
                    + "/" + durationMinutes + "/" + localStart + "/" + streamId + extension;
            return withRawPath(uri, archivePath);
        } catch (Exception invalid) {
            return "";
        }
    }

    private static String withRawPath(URI uri, String path) {
        StringBuilder endpoint = new StringBuilder()
                .append(uri.getScheme()).append("://").append(uri.getRawAuthority()).append(path);
        if (uri.getRawQuery() != null) endpoint.append('?').append(uri.getRawQuery());
        if (uri.getRawFragment() != null) endpoint.append('#').append(uri.getRawFragment());
        return endpoint.toString();
    }

    private static String expand(String template, ReplayRequestPolicy.Request request, TimeZone wallClockZone) {
        long startSeconds = request.requestStartMillis / 1000L;
        long endSeconds = request.requestEndMillis / 1000L;
        long nowSeconds = request.nowMillis / 1000L;
        long durationSeconds = Math.max(1L, (request.requestEndMillis - request.requestStartMillis) / 1000L);
        long offsetSeconds = Math.max(0L, (request.nowMillis - request.programmeStartMillis) / 1000L);
        String value = expandFormattedTimes(template, request, wallClockZone);
        if (value.isEmpty()) return "";
        value = value.replace("{utc}", Long.toString(startSeconds)).replace("${start}", Long.toString(startSeconds));
        value = value.replace("{utcend}", Long.toString(endSeconds)).replace("${end}", Long.toString(endSeconds));
        value = value.replace("{lutc}", Long.toString(nowSeconds))
                .replace("${now}", Long.toString(nowSeconds))
                .replace("${timestamp}", Long.toString(nowSeconds));
        value = value.replace("{duration}", Long.toString(durationSeconds)).replace("${duration}", Long.toString(durationSeconds));
        Matcher matcher = DURATION_DIVISOR.matcher(value);
        StringBuffer divided = new StringBuffer();
        while (matcher.find()) {
            long divisor;
            try { divisor = Long.parseLong(matcher.group(1)); }
            catch (NumberFormatException invalid) { return ""; }
            if (divisor <= 0L) return "";
            matcher.appendReplacement(divided, Long.toString(durationSeconds / divisor));
        }
        matcher.appendTail(divided);
        value = divided.toString();

        matcher = OFFSET_DIVISOR.matcher(value);
        StringBuffer offsets = new StringBuffer();
        while (matcher.find()) {
            long divisor;
            try { divisor = Long.parseLong(matcher.group(1)); }
            catch (NumberFormatException invalid) { return ""; }
            if (divisor <= 0L) return "";
            matcher.appendReplacement(offsets, Long.toString(offsetSeconds / divisor));
        }
        matcher.appendTail(offsets);
        value = offsets.toString();

        // {catchup-id} is a provider-owned EPG identifier, not our internal
        // canonical XMLTV key. Never send a synthetic ID to a provider.
        if (value.contains("{catchup-id}")) {
            String programmeId = clean(request.programmeId);
            // A programme label/canonical EPG key is not proof of a provider-owned
            // catch-up ID. Require the explicit provider-aware request path.
            if (clean(request.providerId).isEmpty()
                    || programmeId.isEmpty() || programmeId.startsWith("xmltv:")) return "";
            try {
                String encoded = java.net.URLEncoder.encode(programmeId, "UTF-8").replace("+", "%20");
                value = value.replace("{catchup-id}", encoded);
            } catch (java.io.UnsupportedEncodingException impossible) {
                return "";
            }
        }
        Calendar utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.ROOT);
        utc.setTimeInMillis(request.requestStartMillis);
        value = value.replace("{Y}", String.format(Locale.ROOT, "%04d", utc.get(Calendar.YEAR)))
                .replace("{m}", two(utc.get(Calendar.MONTH) + 1))
                .replace("{d}", two(utc.get(Calendar.DAY_OF_MONTH)))
                .replace("{H}", two(utc.get(Calendar.HOUR_OF_DAY)))
                .replace("{M}", two(utc.get(Calendar.MINUTE)))
                .replace("{S}", two(utc.get(Calendar.SECOND)));

        // Unknown or unsupported placeholders must fail closed instead of
        // producing a plausible-looking URL that the provider cannot resolve.
        if (Pattern.compile("\\{[^{}]*\\}|\\$\\{[^}]*\\}").matcher(value).find()) return "";

        return value;
    }

    private static String expandFormattedTimes(String template, ReplayRequestPolicy.Request request, TimeZone wallClockZone) {
        Matcher dollar = DOLLAR_FORMATTED_TIME.matcher(template);
        StringBuffer dollarFormatted = new StringBuffer();
        while (dollar.find()) {
            long millis = "utc".equals(dollar.group(1)) ? request.requestStartMillis
                    : ("utcend".equals(dollar.group(1)) ? request.requestEndMillis : request.nowMillis);
            try {
                SimpleDateFormat dateFormat = new SimpleDateFormat(dollar.group(2), Locale.ROOT);
                dateFormat.setLenient(false);
                dateFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
                dollar.appendReplacement(dollarFormatted,
                        Matcher.quoteReplacement(dateFormat.format(new Date(millis))));
            } catch (IllegalArgumentException invalidFormat) {
                return "";
            }
        }
        dollar.appendTail(dollarFormatted);
        Matcher matcher = FORMATTED_TIME.matcher(dollarFormatted.toString());
        StringBuffer out = new StringBuffer();
        while (matcher.find()) {
            long millis = "utc".equals(matcher.group(1)) ? request.requestStartMillis
                    : ("utcend".equals(matcher.group(1)) ? request.requestEndMillis : request.nowMillis);
            matcher.appendReplacement(out, Matcher.quoteReplacement(formatUtc(millis, matcher.group(2))));
        }
        matcher.appendTail(out);
        Matcher alias = FORMATTED_ALIAS.matcher(out.toString());
        StringBuffer aliases = new StringBuffer();
        while (alias.find()) {
            String kind = alias.group(1);
            long millis = "start".equals(kind) ? request.requestStartMillis
                    : ("end".equals(kind) ? request.requestEndMillis : request.nowMillis);
            String formatted = formatAliasTime(millis, alias.group(2));
            if (formatted.isEmpty()) return "";
            alias.appendReplacement(aliases, Matcher.quoteReplacement(formatted));
        }
        alias.appendTail(aliases);
        Matcher bounds = FORMATTED_BOUNDS.matcher(aliases.toString());
        StringBuffer formattedBounds = new StringBuffer();
        while (bounds.find()) {
            long millis = "b".equals(bounds.group(1))
                    ? request.requestStartMillis : request.requestEndMillis;
            try {
                SimpleDateFormat dateFormat = new SimpleDateFormat(bounds.group(2), Locale.ROOT);
                dateFormat.setLenient(false);
                // Explicit :utc and |utc suffixes are UTC. Unsuffixed templates
                // use the provider wall-clock zone: Migu archives are always Beijing
                // time (UTC+8), while ordinary APTV/Xtream-style templates use the
                // device timezone unless their protocol says otherwise.
                boolean explicitUtc = bounds.group(3) != null || bounds.group(4) != null;
                dateFormat.setTimeZone(explicitUtc
                        ? TimeZone.getTimeZone("UTC") : wallClockZone);
                bounds.appendReplacement(formattedBounds,
                        Matcher.quoteReplacement(dateFormat.format(new Date(millis))));
            } catch (IllegalArgumentException invalidFormat) {
                return "";
            }
        }
        bounds.appendTail(formattedBounds);
        return formattedBounds.toString();
    }

    private static TimeZone providerWallClockZone(String liveUrl) {
        try {
            String host = new URI(liveUrl).getHost();
            if (host != null) {
                String value = host.toLowerCase(Locale.ROOT);
                if (value.equals("miguvideo.com") || value.endsWith(".miguvideo.com")
                        || value.equals("migucloud.com") || value.endsWith(".migucloud.com"))
                    return TimeZone.getTimeZone("Asia/Shanghai");
            }
        } catch (Exception ignored) { }
        return TimeZone.getDefault();
    }

    private static String formatAliasTime(long millis, String pattern) {
        // Legacy uppercase-Y aliases retain the compact custom token rules.
        // Other aliases use the conventional SimpleDateFormat alphabet.
        if (pattern.indexOf('Y') >= 0) return formatUtc(millis, pattern);
        try {
            SimpleDateFormat formatter = new SimpleDateFormat(pattern, Locale.ROOT);
            formatter.setLenient(false);
            formatter.setTimeZone(TimeZone.getTimeZone("UTC"));
            return formatter.format(new Date(millis));
        } catch (IllegalArgumentException invalidPattern) {
            return "";
        }
    }

    private static String formatUtc(long millis, String pattern) {
        Calendar calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.ROOT);
        calendar.setTimeInMillis(millis);
        StringBuilder formatted = new StringBuilder();
        for (int i = 0; i < pattern.length(); i++) {
            switch (pattern.charAt(i)) {
                case 'Y': case 'y': formatted.append(String.format(Locale.ROOT, "%04d", calendar.get(Calendar.YEAR))); break;
                case 'm': formatted.append(two(calendar.get(Calendar.MONTH) + 1)); break;
                case 'd': formatted.append(two(calendar.get(Calendar.DAY_OF_MONTH))); break;
                case 'H': formatted.append(two(calendar.get(Calendar.HOUR_OF_DAY))); break;
                case 'M': formatted.append(two(calendar.get(Calendar.MINUTE))); break;
                case 'S': formatted.append(two(calendar.get(Calendar.SECOND))); break;
                default: formatted.append(pattern.charAt(i)); break;
            }
        }
        return formatted.toString();
    }

    private static String two(int value) { return value < 10 ? "0" + value : Integer.toString(value); }
    private static boolean isSafePlaybackEndpoint(String value) {
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme();
            return uri.isAbsolute() && uri.getHost() != null && uri.getRawUserInfo() == null
                    && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)
                    || "rtsp".equalsIgnoreCase(scheme));
        } catch (Exception invalid) { return false; }
    }
    private static Result result(Status status, String endpoint) { return new Result(status, endpoint); }
    private static String clean(String value) { return value == null ? "" : value.trim(); }
}
