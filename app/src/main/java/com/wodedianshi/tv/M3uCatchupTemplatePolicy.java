package com.wodedianshi.tv;

import java.net.URI;
import java.util.Calendar;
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
    private static final Pattern FORMATTED_ALIAS = Pattern.compile("\\$\\{(start|end|now|timestamp):([YmdHMS-]{1,32})\\}");
    private static final Pattern LEGACY_TIME = Pattern.compile("\\$\\{\\((b|e)\\)([yMdHmsS:/._-]{1,32})(?::(utc))?\\}");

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
        // Shift/timeshift are standard UTC query forms. Flussonic publishes
        // its archive as a sibling VOD playlist and needs no catchup-source.
        if ("shift".equals(catchupMode) || "timeshift".equals(catchupMode)
                || ("default".equals(catchupMode) && source.isEmpty())) {
            if (!source.isEmpty()) return result(Status.INVALID_INPUT, "");
            source = "?utc={utc}&lutc={lutc}";
            catchupMode = "append";
        }
        if ("xc".equals(catchupMode) || "xtream".equals(catchupMode)) {
            if (!source.isEmpty()) return result(Status.INVALID_INPUT, "");
            String archive = xtreamTimeshiftUrl(live, request);
            if (archive == null || archive.length() > MAX_ENDPOINT_LENGTH
                    || !isSafeHttpEndpoint(archive)) return result(Status.INVALID_ENDPOINT, "");
            return result(Status.RESOLVED, archive);
        }
        if (("fs".equals(catchupMode) || catchupMode.startsWith("flussonic")) && source.isEmpty()) {
            String archive = flussonicVodUrl(live, catchupMode, request);
            if (archive == null || archive.length() > MAX_ENDPOINT_LENGTH
                    || !isSafeHttpEndpoint(archive)) return result(Status.INVALID_ENDPOINT, "");
            return result(Status.RESOLVED, archive);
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
        if (endpoint.length() > MAX_ENDPOINT_LENGTH || !isSafeHttpEndpoint(endpoint))
            return result(Status.INVALID_ENDPOINT, "");
        return result(Status.RESOLVED, endpoint);
    }

    /**
     * Kodi IPTV Simple Flussonic URL grammar:
     * /mpegts -> /timeshift_abs-{utc}.ts
     * /index.m3u8 -> /timeshift_rel-{offset:1}.m3u8
     * /mono.m3u8 -> /mono-timeshift_rel-{offset:1}.m3u8
     * Preserve provider query tokens and client fragments.
     */
    private static String flussonicVodUrl(String liveUrl, String mode,
            ReplayRequestPolicy.Request request) {
        int fragmentAt = liveUrl.indexOf('#');
        String withoutFragment = fragmentAt >= 0 ? liveUrl.substring(0, fragmentAt) : liveUrl;
        String fragment = fragmentAt >= 0 ? liveUrl.substring(fragmentAt) : "";
        int queryAt = withoutFragment.indexOf('?');
        String path = queryAt >= 0 ? withoutFragment.substring(0, queryAt) : withoutFragment;
        String query = queryAt >= 0 ? withoutFragment.substring(queryAt) : "";
        int slash = path.lastIndexOf('/');
        if (slash <= 0 || slash == path.length() - 1) return null;
        String leaf = path.substring(slash + 1);
        String lowerLeaf = leaf.toLowerCase(Locale.ROOT);
        boolean tsArchive = "fs".equals(mode) || "flussonic-ts".equals(mode)
                || "mpegts".equals(lowerLeaf);
        String archiveLeaf;
        if (tsArchive) {
            archiveLeaf = "timeshift_abs-${start}.ts";
        } else if (lowerLeaf.endsWith(".m3u8")) {
            String stem = leaf.substring(0, leaf.length() - ".m3u8".length());
            archiveLeaf = ("index".equalsIgnoreCase(stem) ? "" : stem + "-")
                    + "timeshift_rel-{offset:1}.m3u8";
        } else {
            // Kodi's generic Flussonic path uses the same relative-HLS or
            // absolute-TS archive form even when the live leaf is not index.m3u8.
            archiveLeaf = tsArchive ? "timeshift_abs-${start}.ts"
                    : "timeshift_rel-{offset:1}.m3u8";
        }
        return path.substring(0, slash + 1) + archiveLeaf + query + fragment;
    }

    /**
     * Xtream Codes catch-up from a plain M3U URL, matching Kodi IPTV Simple:
     * /live/{user}/{pass}/{streamId}.ts -> /timeshift/{user}/{pass}/{minutes}/{date}/{id}.ts.
     * Use Beijing wall time for this China-first client and preserve URL suffix metadata.
     */
    private static String xtreamTimeshiftUrl(String liveUrl, ReplayRequestPolicy.Request request) {
        int fragmentAt = liveUrl.indexOf('#');
        String withoutFragment = fragmentAt >= 0 ? liveUrl.substring(0, fragmentAt) : liveUrl;
        String fragment = fragmentAt >= 0 ? liveUrl.substring(fragmentAt) : "";
        int queryAt = withoutFragment.indexOf('?');
        String path = queryAt >= 0 ? withoutFragment.substring(0, queryAt) : withoutFragment;
        String query = queryAt >= 0 ? withoutFragment.substring(queryAt) : "";
        Matcher matcher = Pattern.compile(
                "^(https?://[^/]+)/(?:live/)?([^/]+)/([^/]+)/([^/\\.]+)(\\.m3u[8]?)?$",
                Pattern.CASE_INSENSITIVE).matcher(path);
        if (!matcher.matches()) return null;
        long durationMinutes = Math.max(1L,
                (request.requestEndMillis - request.requestStartMillis) / 60000L);
        java.text.SimpleDateFormat format =
                new java.text.SimpleDateFormat("yyyy-MM-dd:HH-mm", Locale.ROOT);
        format.setTimeZone(TimeZone.getTimeZone("Asia/Shanghai"));
        String start = format.format(new java.util.Date(request.requestStartMillis));
        try {
            String user = encodePathCredential(matcher.group(2));
            String password = encodePathCredential(matcher.group(3));
            String stream = encodePathCredential(matcher.group(4));
            String extension = matcher.group(5) == null ? ".ts" : matcher.group(5);
            return matcher.group(1) + "/timeshift/" + user + "/" + password + "/"
                    + durationMinutes + "/" + start + "/" + stream + extension + query + fragment;
        } catch (java.io.UnsupportedEncodingException impossible) {
            return null;
        }
    }

    private static String encodePathCredential(String value)
            throws java.io.UnsupportedEncodingException {
        // '+' is literal in a path segment (unlike a form-encoded query value).
        String decoded = java.net.URLDecoder.decode(value.replace("+", "%2B"), "UTF-8");
        return java.net.URLEncoder.encode(decoded, "UTF-8").replace("+", "%20");
    }

    private static String expand(String template, ReplayRequestPolicy.Request request) {
        long startSeconds = request.requestStartMillis / 1000L;
        long endSeconds = request.requestEndMillis / 1000L;
        long nowSeconds = request.nowMillis / 1000L;
        long durationSeconds = Math.max(1L, (request.requestEndMillis - request.requestStartMillis) / 1000L);
        long offsetSeconds = Math.max(0L, (request.nowMillis - request.requestStartMillis) / 1000L);
        String value = expandLegacyTimes(template, request);
        value = expandFormattedTimes(value, request);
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

    /**
     * Kodi/APTV legacy M3U date tokens used by Migu: ${(b)yyyyMMddHHmmss}
     * and ${(e)yyyyMMddHHmmss}. Migu expects Beijing wall time unless :utc is explicit.
     */
    private static String expandLegacyTimes(String template, ReplayRequestPolicy.Request request) {
        Matcher matcher = LEGACY_TIME.matcher(template);
        StringBuffer out = new StringBuffer();
        while (matcher.find()) {
            long millis = "b".equals(matcher.group(1))
                    ? request.requestStartMillis : request.requestEndMillis;
            TimeZone zone = matcher.group(3) == null
                    ? TimeZone.getTimeZone("Asia/Shanghai") : TimeZone.getTimeZone("UTC");
            String formatted;
            try {
                java.text.SimpleDateFormat format =
                        new java.text.SimpleDateFormat(matcher.group(2), Locale.ROOT);
                format.setLenient(false);
                format.setTimeZone(zone);
                formatted = format.format(new java.util.Date(millis));
            } catch (IllegalArgumentException invalidPattern) {
                return "";
            }
            matcher.appendReplacement(out, Matcher.quoteReplacement(formatted));
        }
        matcher.appendTail(out);
        return out.toString();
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
        return aliases.toString();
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
