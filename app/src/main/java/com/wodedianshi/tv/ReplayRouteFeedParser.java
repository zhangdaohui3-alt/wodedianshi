package com.wodedianshi.tv;

import com.wodedianshi.tv.db.ReplayRouteEntity;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

/**
 * Imports an explicitly configured replay-route feed.
 *
 * Accepted rows follow the independently published replay_list shape used by
 * several TV catalogues: ename, src, isp, bt, psize, vfmt, afmt, timeshift,
 * score and work. Optional providerChannelId/tvg_id and catchupDays are
 * required before a route can enter playback. src is treated only as an
 * explicit complete archive URL template (default mode), never as a live URL.
 * No provider signing or private API protocol is implemented.
 */
public final class ReplayRouteFeedParser {
    private ReplayRouteFeedParser() {}

    public static final class Result {
        public final List<ReplayRouteEntity> routes;
        public final int rejectedRows;
        private Result(List<ReplayRouteEntity> routes, int rejectedRows) {
            this.routes = Collections.unmodifiableList(routes);
            this.rejectedRows = rejectedRows;
        }
    }

    public static Result parse(String feedId, String json, long fetchedAt) {
        if (empty(feedId) || empty(json) || fetchedAt <= 0L) {
            return new Result(new ArrayList<>(), 0);
        }
        try {
            Object root = new JSONTokener(json).nextValue();
            JSONArray rows = rowsFrom(root);
            ArrayList<ReplayRouteEntity> accepted = new ArrayList<>();
            int rejected = 0;
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null) { rejected++; continue; }
                String channel = clean(row.optString("ename", ""));
                String source = clean(row.optString("src", ""));
                String providerChannelId = clean(row.optString("providerChannelId",
                        row.optString("tvg_id", row.optString("tvgId", ""))));
                String catchupDays = clean(row.optString("catchupDays",
                        row.optString("catchup_days", "")));
                if (empty(channel) || empty(providerChannelId) || !validDays(catchupDays)
                        || !hasTimePlaceholder(source) || !isHttpUrl(source)) {
                    rejected++;
                    continue;
                }
                accepted.add(new ReplayRouteEntity(
                        feedId.trim(), channel, providerChannelId, source, catchupDays,
                        clean(row.optString("isp", "")),
                        clean(row.optString("bt", row.optString("psize", ""))),
                        clean(row.optString("vfmt", "")),
                        clean(row.optString("afmt", "")),
                        clean(row.optString("timeshift", "")),
                        clean(row.optString("work", "")),
                        row.optInt("score", 0), fetchedAt));
            }
            return new Result(accepted, rejected);
        } catch (JSONException malformed) {
            return new Result(new ArrayList<>(), 0);
        }
    }

    private static JSONArray rowsFrom(Object value) {
        if (value instanceof JSONArray) return (JSONArray) value;
        if (!(value instanceof JSONObject)) return new JSONArray();
        JSONObject root = (JSONObject) value;
        JSONArray rows = root.optJSONArray("replay_list");
        if (rows == null) rows = root.optJSONArray("data");
        if (rows == null) rows = root.optJSONArray("rows");
        return rows == null ? new JSONArray() : rows;
    }

    private static boolean validDays(String value) {
        try {
            int days = Integer.parseInt(value);
            return days > 0 && days <= 30;
        } catch (Exception invalid) {
            return false;
        }
    }

    private static boolean hasTimePlaceholder(String value) {
        String lower = value == null ? "" : value.toLowerCase(Locale.ROOT);
        // Keep feed admission aligned with M3uCatchupTemplatePolicy: reject
        // unknown tokens, but do not discard valid provider templates that use
        // local UTC ("lutc"), formatted aliases, or the common start/end forms.
        return lower.contains("${utc:") || lower.contains("${utcend:")
                || lower.contains("${lutc:") || lower.contains("${start:")
                || lower.contains("${end:") || lower.contains("${now:")
                || lower.contains("${timestamp:") || lower.contains("${(b)")
                || lower.contains("${(e)") || lower.contains("{utc:")
                || lower.contains("{utcend:") || lower.contains("{lutc:")
                || lower.contains("{utc}") || lower.contains("{utcend}")
                || lower.contains("{lutc}") || lower.contains("${start}")
                || lower.contains("${end}") || lower.contains("${now}")
                || lower.contains("${timestamp}");
    }

    private static boolean isHttpUrl(String value) {
        try {
            String uriSafeTemplate = value.replaceAll("\\$?\\{[^}]{1,64}\\}", "placeholder");
            URI uri = URI.create(uriSafeTemplate);
            String scheme = uri.getScheme();
            return uri.isAbsolute() && uri.getHost() != null
                    && scheme != null
                    && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme));
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private static boolean empty(String value) {
        return value == null || value.trim().isEmpty();
    }
}
