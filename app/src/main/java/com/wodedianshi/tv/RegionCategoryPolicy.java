package com.wodedianshi.tv;

import java.util.Locale;
import java.util.regex.Pattern;

/** Strict region matching for Hong Kong, Macau and Taiwan channel categories. */
final class RegionCategoryPolicy {
    private static final Pattern HK = Pattern.compile("(^|[^a-z])hk([^a-z]|$)");
    private static final Pattern MO = Pattern.compile("(^|[^a-z])mo([^a-z]|$)");
    private static final Pattern TW = Pattern.compile("(^|[^a-z])tw([^a-z]|$)");
    private static final Pattern TAIWAN = Pattern.compile("(^|[^a-z])taiwan([^a-z]|$)");
    private static final Pattern CTI = Pattern.compile("(^|[^a-z])cti([^a-z]|$)");

    // Some feeds qualify the country-suffixed EPG identifier with a known
    // stream quality tag. Accept only the exact identifier format, not URLs,
    // arbitrary suffixes or a country substring in a foreign identifier.
    private static final Pattern CN_EPG_ID = Pattern.compile(
            "[a-z0-9][a-z0-9._-]*\\.cn(?:@(?:sd|hd|fhd|uhd|4k|8k|480p|576p|720p|1080[pi]|2160p|4320p))?");

    private RegionCategoryPolicy() {}

    /** Keeps Chinese regional and national channels in China when found in global indexes. */
    static String catalogueScope(String name, String group, String tvgName,
                                 String tvgId, String requestedScope) {
        String combinedName = metadataName(name, tvgName, tvgId);
        String scope=catalogueScope(combinedName, group, requestedScope);
        // Country-qualified EPG IDs are metadata, not playback URLs.
        if("global".equals(scope)&&tvgId!=null
                &&CN_EPG_ID.matcher(tvgId.trim().toLowerCase(Locale.ROOT)).matches())
            return "china";
        return scope;
    }

    static String catalogueScope(String name, String group, String requestedScope) {
        if (!"global".equals(requestedScope)) return requestedScope;
        if (isHongKongMacauTaiwan(name, group)) return "china";
        String metadata = (name == null ? "" : name) + " " + (group == null ? "" : group);
        String normalizedGroup = normalize(group);
        // Aggregated M3U feeds often classify local county stations under
        // "中国大陆 · 新闻" instead of putting the province in each channel name.
        if (normalizedGroup.contains("中国大陆") || normalizedGroup.contains("mainland china")
                || normalizedGroup.equals("china") || normalizedGroup.equals("中国")
                || normalizedGroup.equals("中华人民共和国")
                || normalizedGroup.matches("^(?:china|中国)\\s*[·|;:/\\-]\\s*.+$")) {
            return "china";
        }
        if (!ChannelNamePolicy.provinceForLocalChannel(metadata).isEmpty()) return "china";
        if (!ChannelNamePolicy.canonicalBroadcasterName(name, "", "", group).isEmpty()) return "china";
        return requestedScope;
    }

    static boolean isHongKongMacauTaiwan(String name, String group) {
        return !subcategory(name, group).isEmpty();
    }

    /** Region classification must use the same EPG identity fields as catalogue scope. */
    static boolean isHongKongMacauTaiwan(String name, String group,
            String tvgName, String tvgId) {
        return isHongKongMacauTaiwan(metadataName(name, tvgName, tvgId), group);
    }

    /** Returns a dedicated child category, or 港澳台 when metadata is only generic. */
    static String subcategory(String name, String group,
            String tvgName, String tvgId) {
        return subcategory(metadataName(name, tvgName, tvgId), group);
    }

    static String subcategory(String name, String group) {
        String n = normalize(name);
        String g = normalize(group);
        if (n.contains("香港") || g.contains("香港") || n.equals("hong kong")
                || n.equals("hongkong") || g.equals("hong kong") || g.equals("hongkong")
                || HK.matcher(n).find() || HK.matcher(g).find()) return "香港";
        if (n.contains("澳门") || g.contains("澳门") || n.equals("macau") || n.equals("macao")
                || g.equals("macau") || g.equals("macao")
                || MO.matcher(n).find() || MO.matcher(g).find()) return "澳门";
        // 中天/CTi is a Taiwan broadcaster. Some aggregated feeds expose only
        // the station name or EPG identity and label the group generically (for
        // example, "News" or a platform bucket), so region cannot depend on group.
        if (n.contains("台湾") || g.contains("台湾") || n.contains("中天") || g.contains("中天")
                || TAIWAN.matcher(n).find() || TAIWAN.matcher(g).find()
                || TW.matcher(n).find() || TW.matcher(g).find()
                || CTI.matcher(n).find() || CTI.matcher(g).find())
            return "台湾";
        if (n.contains("港澳台") || g.contains("港澳台") || n.contains("港澳") || g.contains("港澳")
                || n.contains("港台") || g.contains("港台")) return "港澳台";
        return "";
    }

    private static String metadataName(String name, String tvgName, String tvgId) {
        return (name == null ? "" : name) + " "
                + (tvgName == null ? "" : tvgName) + " "
                + (tvgId == null ? "" : tvgId);
    }

    private static String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT)
                .replace('臺', '台').replace('灣', '湾').replace("澳門", "澳门");
    }
}
