package com.wodedianshi.tv;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Explicit public CCTV channel identities used by the independent Yangshipin
 * historical-timeshift protocol. PID and SID are deliberately kept separate
 * from Migu ProgramID and from the app's canonical channel key.
 */
public final class YangshipinReplayChannelPolicy {
    public static final class Identity {
        public final String channelKey;
        public final String pid;
        public final String sid;
        public final String stream;

        private Identity(String channelKey, String pid, String sid, String stream) {
            this.channelKey = channelKey;
            this.pid = pid;
            this.sid = sid;
            this.stream = stream;
        }
    }

    // Independent implementations currently expose JCE timeshift only for this
    // verified CCTV subset. Keep mapped PID/SID metadata separate from actual
    // replay availability so unsupported channels never advertise a dead route.
    private static final java.util.Set<String> TIMESHIFT_SUPPORTED =
            Collections.unmodifiableSet(new java.util.HashSet<>(java.util.Arrays.asList(
                    "cctv1", "cctv2", "cctv3", "cctv4", "cctv5", "cctv5plus",
                    "cctv6", "cctv7", "cctv8", "cctv9", "cctv10", "cctv13", "cctv8k")));

    private static final Map<String, Identity> CHANNELS;
    static {
        LinkedHashMap<String, Identity> values = new LinkedHashMap<>();
        add(values, "cctv1", "600001859", "2024078201", "fhd");
        add(values, "cctv2", "600001800", "2024075401", "fhd");
        add(values, "cctv3", "600001801", "2024068501", "fhd");
        add(values, "cctv4", "600001814", "2029797101", "fhd");
        add(values, "cctv5", "600001818", "2024078401", "fhd");
        add(values, "cctv5plus", "600001817", "2024078001", "fhd");
        add(values, "cctv6", "600108442", "2013693901", "fhd");
        add(values, "cctv7", "600004092", "2024072001", "fhd");
        add(values, "cctv8", "600001803", "2029793001", "fhd");
        add(values, "cctv9", "600004078", "2024078601", "fhd");
        add(values, "cctv10", "600001805", "2024078701", "fhd");
        add(values, "cctv11", "600001806", "2027248701", "fhd");
        add(values, "cctv12", "600001807", "2027248801", "fhd");
        add(values, "cctv13", "600001811", "2029797201", "fhd");
        add(values, "cctv14", "600001809", "2027248901", "fhd");
        add(values, "cctv15", "600001815", "2027249001", "fhd");
        add(values, "cctv16", "600098637", "2027249101", "fhd");
        add(values, "cctv16_4k", "600099502", "2027249301", "fhd");
        add(values, "cctv17", "600001810", "2027249401", "fhd");
        add(values, "cctv4k", "600002264", "2029810301", "fhd");
        add(values, "cctv8k", "600156816", "2026774101", "fhd");
        CHANNELS = Collections.unmodifiableMap(values);
    }

    private YangshipinReplayChannelPolicy() {}

    private static void add(Map<String, Identity> values, String key,
            String pid, String sid, String stream) {
        values.put(key, new Identity(key, pid, sid, stream));
    }

    /** Accepts only known channel keys; never guesses from display-name fragments. */
    public static Identity forChannelKey(String channelKey) {
        if (channelKey == null) return null;
        String key = channelKey.trim().toLowerCase(Locale.ROOT)
                .replace('-', '_').replace('+', 'p').replace(' ', '_');
        if ("cctv5p".equals(key) || "cctv_5p".equals(key) || "cctv_5_plus".equals(key)) key = "cctv5plus";
        if ("cctv_1".equals(key)) key = "cctv1";
        if ("cctv_2".equals(key)) key = "cctv2";
        if ("cctv_3".equals(key)) key = "cctv3";
        if ("cctv_4".equals(key)) key = "cctv4";
        if ("cctv_5".equals(key)) key = "cctv5";
        if ("cctv_6".equals(key)) key = "cctv6";
        if ("cctv_7".equals(key)) key = "cctv7";
        if ("cctv_8".equals(key)) key = "cctv8";
        if ("cctv_9".equals(key)) key = "cctv9";
        if ("cctv_10".equals(key)) key = "cctv10";
        if ("cctv_11".equals(key)) key = "cctv11";
        if ("cctv_12".equals(key)) key = "cctv12";
        if ("cctv_13".equals(key)) key = "cctv13";
        if ("cctv_14".equals(key)) key = "cctv14";
        if ("cctv_15".equals(key)) key = "cctv15";
        if ("cctv_16".equals(key)) key = "cctv16";
        if ("cctv_17".equals(key)) key = "cctv17";
        return TIMESHIFT_SUPPORTED.contains(key) ? CHANNELS.get(key) : null;
    }

    /**
     * Resolve exact CCTV aliases, but reject contradictory name/tvgName identities.
     * A channel-name mismatch must never silently attach another channel's PID/SID.
     */
    public static Identity forChannelLabel(String name, String tvgName) {
        Identity byName = identityForLabel(name);
        Identity byTvgName = identityForLabel(tvgName);
        if (byName != null && byTvgName != null
                && !byName.channelKey.equals(byTvgName.channelKey)) return null;
        return byName != null ? byName : byTvgName;
    }

    private static Identity identityForLabel(String label) {
        if (label == null || label.trim().isEmpty()) return null;
        Identity direct = forChannelKey(label);
        if (direct != null) return direct;
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile(
                "^(?:中国中央电视台\\s*)?CCTV[-_ ]?(\\d{1,2})(\\+)?(?=$|\\s|[\\u4e00-\\u9fff]).*$",
                java.util.regex.Pattern.CASE_INSENSITIVE);
        java.util.regex.Matcher matcher = pattern.matcher(label.trim());
        if (!matcher.matches()) return null;
        String key = "cctv" + matcher.group(1)
                + (matcher.group(2) == null ? "" : "plus");
        return forChannelKey(key);
    }

    public static String providerIdForChannelKey(String channelKey) {
        Identity identity = forChannelKey(channelKey);
        return identity == null ? "" : "yangshipin:" + identity.channelKey;
    }

    public static String channelKeyFromProviderId(String providerId) {
        if (providerId == null || !providerId.startsWith("yangshipin:")) return "";
        Identity identity = forChannelKey(providerId.substring("yangshipin:".length()));
        return identity == null ? "" : identity.channelKey;
    }

    public static String routeMarker(String channelKey) {
        Identity identity = forChannelKey(channelKey);
        return identity == null ? "" : "yangshipin://" + identity.channelKey;
    }

    public static boolean isRouteMarker(String endpoint, String providerId) {
        String key = channelKeyFromProviderId(providerId);
        return !key.isEmpty() && routeMarker(key).equals(endpoint);
    }

    public static int mappedChannelCount() {
        return TIMESHIFT_SUPPORTED.size();
    }
}
