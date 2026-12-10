package com.wodedianshi.tv;

import com.wodedianshi.tv.db.EpgProgrammeEntity;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import org.json.JSONArray;
import org.json.JSONObject;

/** Provider-neutral CNTV EPG identity, date-window and response policy. */
final class CntvEpgPolicy {
    private static final int MAX_DAYS_PER_LOOKUP = 10;
    private CntvEpgPolicy() {}

    static String channelCode(String name, String tvgName) {
        String byName = codeForAlias(name);
        String byTvgName = codeForAlias(tvgName);
        if (byName != null && byTvgName != null && !byName.equals(byTvgName)) return null;
        return byName != null ? byName : byTvgName;
    }

    private static String codeForAlias(String alias) {
        String value = clean(alias).toUpperCase(Locale.ROOT).replaceAll("[\\s_-]", "");
        if (value.isEmpty()) return null;
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("CCTV(4欧洲|4美洲|5\\+|1[0-5]|17|[1-9])(?![0-9])").matcher(value);
        HashSet<String> matches = new HashSet<>();
        while (matcher.find()) {
            String token = matcher.group(1);
            if ("4欧洲".equals(token)) matches.add("cctveurope");
            else if ("4美洲".equals(token)) matches.add("cctvamerica");
            else if ("5+".equals(token)) matches.add("cctv5plus");
            else if ("9".equals(token)) matches.add("cctvjilu");
            else if ("14".equals(token)) matches.add("cctvchild");
            else matches.add("cctv" + token);
        }
        return matches.size() == 1 ? matches.iterator().next() : null;
    }

    static List<EpgProgrammeEntity> parseResponse(String json, String code, String feedId,
            String channelId, String providerChannelId, long fetchedAt,
            long windowStartMillis, long windowEndMillis) {
        if (empty(json) || empty(code) || empty(feedId) || empty(channelId)
                || empty(providerChannelId) || fetchedAt <= 0L
                || windowEndMillis <= windowStartMillis) return Collections.emptyList();
        try {
            JSONObject root = new JSONObject(json);
            JSONObject body = root.optJSONObject(code);
            JSONArray items = body == null ? null : body.optJSONArray("program");
            if (items == null) return Collections.emptyList();
            ArrayList<EpgProgrammeEntity> result = new ArrayList<>();
            HashSet<String> seen = new HashSet<>();
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) continue;
                String title = clean(item.optString("t", ""));
                long start = readTimestamp(item.opt("st"));
                long end = readTimestamp(item.opt("et"));
                if (empty(title) || start <= 0L || end <= start
                        || start >= windowEndMillis || end <= windowStartMillis) continue;
                String key = start + "|" + end + "|" + title;
                if (!seen.add(key)) continue;
                result.add(new EpgProgrammeEntity(feedId, channelId, providerChannelId,
                        start, end, title, "", fetchedAt));
            }
            return Collections.unmodifiableList(result);
        } catch (org.json.JSONException malformed) {
            return Collections.emptyList();
        }
    }

    static List<String> chinaDays(long startMillis, long endMillis) {
        if (endMillis <= startMillis) return Collections.emptyList();
        TimeZone china = TimeZone.getTimeZone("Asia/Shanghai");
        Calendar cursor = Calendar.getInstance(china, Locale.ROOT);
        cursor.setTimeInMillis(startMillis);
        cursor.set(Calendar.HOUR_OF_DAY, 0);
        cursor.set(Calendar.MINUTE, 0);
        cursor.set(Calendar.SECOND, 0);
        cursor.set(Calendar.MILLISECOND, 0);
        SimpleDateFormat format = new SimpleDateFormat("yyyyMMdd", Locale.ROOT);
        format.setTimeZone(china);
        ArrayList<String> result = new ArrayList<>();
        while (cursor.getTimeInMillis() <= endMillis && result.size() < MAX_DAYS_PER_LOOKUP) {
            result.add(format.format(cursor.getTime()));
            cursor.add(Calendar.DAY_OF_MONTH, 1);
        }
        return Collections.unmodifiableList(result);
    }

    private static long readTimestamp(Object value) {
        if (value instanceof Number) {
            double number = ((Number) value).doubleValue();
            if (Double.isNaN(number) || Double.isInfinite(number) || number <= 0d) return 0L;
            long result = (long) number;
            return result < 100000000000L ? result * 1000L : result;
        }
        if (value instanceof String) {
            String text = ((String) value).trim();
            if (!text.matches("[0-9]{9,17}")) return 0L;
            try {
                long result = Long.parseLong(text);
                return result < 100000000000L ? result * 1000L : result;
            } catch (NumberFormatException ignored) { return 0L; }
        }
        return 0L;
    }

    private static boolean empty(String value) { return value == null || value.trim().isEmpty(); }
    private static String clean(String value) { return value == null ? "" : value.trim(); }
}
