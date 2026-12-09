package com.wodedianshi.tv;

import java.net.URI;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves explicit M3U catch-up templates and documented provider URL modes.
 * Unsupported or ambiguous provider URL shapes fail closed; this class never
 * probes a server or invents account/channel identities.
 */
public final class M3uCatchupTemplatePolicy {
    private static final int MAX_ENDPOINT_LENGTH = 8192;
    private static final Pattern DURATION_DIVISOR = Pattern.compile("\\{duration:([0-9]{1,6})\\}");
    private static final Pattern OFFSET_DIVISOR = Pattern.compile("\\{offset:([0-9]{1,6})\\}");
    private static final Pattern FORMATTED_TIME = Pattern.compile("\\{(utc|utcend|lutc):([YmdHMS./:_-]{1,32})\\}");
    private static final Pattern FORMATTED_ALIAS = Pattern.compile("\\$\\{(start|end|now|timestamp):([YmdHMS-]{1,32})\\}");
    // APTV/Kodi-style documented M3U tokens: ${ (b)yyyyMMddHHmmss[:utc] } and ${ (e)... }.
    private static final Pattern APTV_FORMATTED_TIME = Pattern.compile("\\$\\{\\(([be])\\)([yMdHmsS./:_-]{1,32})(:utc)?\\}");
    private static final Pattern APTV_TIMESTAMP = Pattern.compile("\\$\\{\\(([be])\\)timestamp\\}");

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
        String rawLive = clean(liveUrl);
        int pipeIndex = rawLive.indexOf('|');
        String liveHeaders = pipeIndex >= 0 ? rawLive.substring(pipeIndex) : "";
        String live = pipeIndex >= 0 ? rawLive.substring(0, pipeIndex) : rawLive;
        String catchupMode = clean(mode).toLowerCase(Locale.ROOT);
        String source = clean(template);
        if (request == null || !request.isReady() || live.isEmpty()) return result(Status.INVALID_INPUT, "");
        // Kodi IPTV Simple's "shift" mode is a defined shorthand for the
        // standard UTC start/current-time query. It needs no provider template.
        if ("shift".equals(catchupMode) || "timeshift".equals(catchupMode)) {
            if (!source.isEmpty()) return result(Status.INVALID_INPUT, "");
            source = "?utc={utc}&lutc={lutc}";
            catchupMode = "append";
        }
        if (isFlussonicMode(catchupMode)) {
            if (!source.isEmpty()) return result(Status.INVALID_INPUT, "");
            source = buildFlussonicTemplate(live, catchupMode);
            if (source.isEmpty()) return result(Status.INVALID_ENDPOINT, "");
            catchupMode = "default";
        }
        if ("xc".equals(catchupMode) || "xtream".equals(catchupMode)) {
            if (!source.isEmpty()) return result(Status.INVALID_INPUT, "");
            source = buildXtreamCodesTemplate(live);
            if (source.isEmpty()) return result(Status.INVALID_ENDPOINT, "");
            catchupMode = "default";
        }
        if (!"default".equals(catchupMode) && !"append".equals(catchupMode))
            return result(Status.UNSUPPORTED_MODE, "");
        if (source.isEmpty()) return result(Status.MISSING_TEMPLATE, "");
        String expanded = expand(source, request);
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
        // Preserve Kodi/Channelbox M3U pipe headers on archive requests.
        if (!liveHeaders.isEmpty() && endpoint.indexOf('|') < 0) endpoint += liveHeaders;
        String endpointForValidation = endpoint;
        int endpointPipe = endpointForValidation.indexOf('|');
        if (endpointPipe >= 0) endpointForValidation = endpointForValidation.substring(0, endpointPipe);
        if (endpoint.length() > MAX_ENDPOINT_LENGTH || !isSafeHttpEndpoint(endpointForValidation))
            return result(Status.INVALID_ENDPOINT, "");
        return result(Status.RESOLVED, endpoint);
    }

    /**
     * Xtream Codes archive route documented by Kodi IPTV Simple.
     * Ambiguous URL layouts fail closed; credentials remain in the path.
     */
    private static String buildXtreamCodesTemplate(String liveUrl) {
        try {
            URI uri = new URI(liveUrl);
            String scheme = uri.getScheme();
            String authority = uri.getRawAuthority();
            String path = uri.getRawPath();
            if (!uri.isAbsolute() || uri.getHost() == null || authority == null
                    || uri.getRawUserInfo() != null
                    || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    || uri.getRawQuery() != null || uri.getRawFragment() != null || path == null) return "";
            String[] parts = path.split("/", -1);
            int offset = parts.length > 0 && parts[0].isEmpty() ? 1 : 0;
            if (parts.length - offset == 4 && "live".equals(parts[offset])) offset++;
            if (parts.length - offset != 3) return "";
            String username = parts[offset], password = parts[offset + 1], stream = parts[offset + 2];
            if (username.isEmpty() || password.isEmpty() || stream.isEmpty()) return "";
            String extension = ".ts";
            int dot = stream.lastIndexOf('.');
            if (dot >= 0) {
                String suffix = stream.substring(dot).toLowerCase(Locale.ROOT);
                if (!".ts".equals(suffix) && !".m3u8".equals(suffix) && !".m3u".equals(suffix)) return "";
                extension = suffix;
                stream = stream.substring(0, dot);
            }
            if (stream.isEmpty() || stream.contains("/") || stream.contains("\\")) return "";
            return scheme + "://" + authority + "/timeshift/" + username + "/" + password
                    + "/{duration:60}/${(b)yyyy-MM-dd:HH-mm}/" + stream + extension;
        } catch (Exception invalid) {
            return "";
        }
    }

    /** Modes whose URL is generated from the exact live route and needs no explicit template. */
    public static boolean supportsGeneratedMode(String mode) {
        String normalized = clean(mode).toLowerCase(Locale.ROOT);
        return "shift".equals(normalized) || "timeshift".equals(normalized)
                || "xc".equals(normalized) || "xtream".equals(normalized)
                || isFlussonicMode(normalized);
    }

    private static boolean isFlussonicMode(String mode) {
        return "flussonic".equals(mode) || "flussonic-hls".equals(mode)
                || "flussonic-ts".equals(mode) || "fs".equals(mode);
    }

    /**
     * Flussonic URL layouts follow IPTV Simple's documented path conventions.
     * HLS uses a relative offset; MPEG-TS uses an absolute UTC start timestamp.
     * Query credentials/tokens are retained verbatim and never logged here.
     */
    private static String buildFlussonicTemplate(String liveUrl, String mode) {
        try {
            URI uri = new URI(liveUrl);
            String scheme = uri.getScheme();
            String authority = uri.getRawAuthority();
            String path = uri.getRawPath();
            if (!uri.isAbsolute() || uri.getHost() == null || authority == null
                    || uri.getRawUserInfo() != null
                    || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    || path == null || path.length() < 2 || path.endsWith("/")) return "";
            int slash = path.lastIndexOf('/');
            String channelPath = slash > 0 ? path.substring(0, slash) : "";
            String last = path.substring(slash + 1);
            if (channelPath.isEmpty() || last.isEmpty()) return "";

            boolean transportStream = "flussonic-ts".equals(mode) || "mpegts".equals(last)
                    || last.toLowerCase(Locale.ROOT).endsWith(".ts");
            String archivePath;
            if (transportStream) {
                archivePath = channelPath + "/timeshift_abs-${start}.ts";
            } else if (last.endsWith(".m3u8")) {
                String listType = last.substring(0, last.length() - ".m3u8".length());
                String archiveName = "index".equals(listType)
                        ? "timeshift_rel-{offset:1}.m3u8"
                        : listType + "-timeshift_rel-{offset:1}.m3u8";
                archivePath = channelPath + "/" + archiveName;
            } else {
                archivePath = channelPath + "/timeshift_rel-{offset:1}.m3u8";
            }
            StringBuilder endpoint = new StringBuilder()
                    .append(scheme).append("://").append(authority).append(archivePath);
            if (uri.getRawQuery() != null) endpoint.append('?').append(uri.getRawQuery());
            if (uri.getRawFragment() != null) endpoint.append('#').append(uri.getRawFragment());
            return endpoint.toString();
        } catch (Exception invalid) {
            return "";
        }
    }

    private static String expand(String template, ReplayRequestPolicy.Request request) {
        long startSeconds = request.requestStartMillis / 1000L;
        long endSeconds = request.requestEndMillis / 1000L;
        long nowSeconds = request.nowMillis / 1000L;
        long durationSeconds = Math.max(1L, (request.requestEndMillis - request.requestStartMillis) / 1000L);
        long offsetSeconds = Math.max(0L, (request.nowMillis - request.programmeStartMillis) / 1000L);
        String value = expandFormattedTimes(template, request);
        Matcher aptvTimestamp = APTV_TIMESTAMP.matcher(value);
        StringBuffer timestampExpanded = new StringBuffer();
        while (aptvTimestamp.find()) {
            long timestamp = "b".equals(aptvTimestamp.group(1)) ? startSeconds : endSeconds;
            aptvTimestamp.appendReplacement(timestampExpanded, Long.toString(timestamp));
        }
        aptvTimestamp.appendTail(timestampExpanded);
        value = timestampExpanded.toString();
        // Expand dollar-prefixed aliases before their brace-only suffixes:
        // "{start}" is also a substring of "${start}" and would otherwise leave a stray "$".
        value = value.replace("${start}", Long.toString(startSeconds))
                .replace("{utc}", Long.toString(startSeconds)).replace("{start}", Long.toString(startSeconds));
        value = value.replace("${end}", Long.toString(endSeconds))
                .replace("{utcend}", Long.toString(endSeconds)).replace("{end}", Long.toString(endSeconds));
        value = value.replace("${now}", Long.toString(nowSeconds))
                .replace("${timestamp}", Long.toString(nowSeconds))
                .replace("{lutc}", Long.toString(nowSeconds)).replace("{now}", Long.toString(nowSeconds));
        value = value.replace("${duration}", Long.toString(durationSeconds))
                .replace("{duration}", Long.toString(durationSeconds));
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

        value = value.replace("{offset}", Long.toString(offsetSeconds)).replace("${offset}", Long.toString(offsetSeconds));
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
        Matcher zoneMatcher = Pattern.compile("\\{tz=([^}]{1,128})\\}").matcher(value);
        String zoneId = "UTC";
        if (zoneMatcher.find()) {
            zoneId = zoneMatcher.group(1).trim();
            value = zoneMatcher.replaceAll("");
            TimeZone selectedZone = TimeZone.getTimeZone(zoneId);
            if (selectedZone.getID().equals("GMT") && !"GMT".equalsIgnoreCase(zoneId)
                    && !"UTC".equalsIgnoreCase(zoneId)) return "";
        }
        Calendar utc = Calendar.getInstance(TimeZone.getTimeZone(zoneId), Locale.ROOT);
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

    private static String expandFormattedTimes(String template, ReplayRequestPolicy.Request request) {
        Matcher matcher = FORMATTED_TIME.matcher(template);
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
            alias.appendReplacement(aliases,
                    Matcher.quoteReplacement(formatUtc(millis, alias.group(2))));
        }
        alias.appendTail(aliases);

        // Match the widely used APTV M3U convention. "b" is programme start,
        // "e" is programme end; an explicit :utc suffix selects UTC, otherwise
        // the device's local timezone is used just like a normal M3U player.
        Matcher aptv = APTV_FORMATTED_TIME.matcher(aliases.toString());
        StringBuffer aptvExpanded = new StringBuffer();
        while (aptv.find()) {
            long millis = "b".equals(aptv.group(1))
                    ? request.requestStartMillis : request.requestEndMillis;
            SimpleDateFormat formatter = new SimpleDateFormat(aptv.group(2), Locale.ROOT);
            formatter.setTimeZone(TimeZone.getTimeZone(
                    aptv.group(3) == null ? TimeZone.getDefault().getID() : "UTC"));
            aptv.appendReplacement(aptvExpanded,
                    Matcher.quoteReplacement(formatter.format(new Date(millis))));
        }
        aptv.appendTail(aptvExpanded);
        return aptvExpanded.toString();
    }

    private static String formatUtc(long millis, String pattern) {
        Calendar calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.ROOT);
        calendar.setTimeInMillis(millis);
        StringBuilder formatted = new StringBuilder();
        for (int i = 0; i < pattern.length(); i++) {
            switch (pattern.charAt(i)) {
                case 'Y': formatted.append(String.format(Locale.ROOT, "%04d", calendar.get(Calendar.YEAR))); break;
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
    private static boolean isSafeHttpEndpoint(String value) {
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme();
            return uri.isAbsolute() && uri.getHost() != null && uri.getRawUserInfo() == null
                    && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme));
        } catch (Exception invalid) { return false; }
    }
    private static Result result(Status status, String endpoint) { return new Result(status, endpoint); }
    private static String clean(String value) { return value == null ? "" : value.trim(); }
}
