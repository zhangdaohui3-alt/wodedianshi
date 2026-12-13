package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Read-only parser for common MacCMS/TVBox-compatible JSON VOD responses. */
public final class CmsVodApiParser {
    private CmsVodApiParser() {}

    public static final class Item {
        public final String id;
        public final String title;
        public final String posterUrl;
        public final String year;
        public final String remarks;
        public final String synopsis;
        public final String playFrom;
        public final String playUrl;

        Item(String id, String title, String posterUrl, String year, String remarks,
             String synopsis, String playFrom, String playUrl) {
            this.id = safe(id);
            this.title = safe(title);
            this.posterUrl = safe(posterUrl);
            this.year = safe(year);
            this.remarks = safe(remarks);
            this.synopsis = safe(synopsis);
            this.playFrom = safe(playFrom);
            this.playUrl = safe(playUrl);
        }

        /** Presence of play metadata is not proof that the stream is currently playable. */
        public boolean hasPlayMetadata() { return !playUrl.isEmpty(); }

        /** Parsed multi-line playback choices; metadata remains distinct from playable verification. */
        public VodPlaybackSourceParser.Result parsePlaybackSources() {
            return VodPlaybackSourceParser.parse(playFrom, playUrl);
        }
    }

    public static final class Page {
        public final int page;
        public final int pageCount;
        public final int limit;
        public final int total;
        public final List<Item> items;

        Page(int page, int pageCount, int limit, int total, List<Item> items) {
            this.page = Math.max(1, page);
            this.pageCount = Math.max(1, pageCount);
            this.limit = Math.max(0, limit);
            this.total = Math.max(0, total);
            this.items = Collections.unmodifiableList(items);
        }
    }

    public static Page parse(String json) throws org.json.JSONException {
        String payload = json == null ? "{}" : json.trim();
        if (payload.startsWith("<")) {
            try {
                return CmsVodXmlParser.parse(payload);
            } catch (Exception invalidXml) {
                throw new org.json.JSONException("Invalid or unsafe CMS XML response: "
                        + invalidXml.getMessage());
            }
        }
        JSONObject root = new JSONObject(payload);
        JSONObject data = root.optJSONObject("data");
        JSONObject result = root.optJSONObject("result");
        JSONArray rows = root.optJSONArray("list");
        if (rows == null && data != null) rows = data.optJSONArray("list");
        if (rows == null && result != null) rows = result.optJSONArray("list");
        if (rows == null && data != null) rows = data.optJSONArray("data");
        if (rows == null && data != null) rows = data.optJSONArray("vod");
        if (rows == null && root.opt("data") instanceof JSONArray) rows = root.optJSONArray("data");
        if (rows == null) rows = new JSONArray();

        int page = firstInt(root, data, result, "page", 1);
        int limit = firstInt(root, data, result, "limit", rows.length());
        int total = firstInt(root, data, result, "total", rows.length());
        int inferredPageCount = inferPageCount(total, limit);
        int pageCount = firstInt(root, data, result, "pagecount",
                firstInt(root, data, result, "page_count", inferredPageCount));

        ArrayList<Item> items = new ArrayList<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            String id = first(row, "vod_id", "id", "video_id");
            String title = first(row, "vod_name", "name", "title");
            if (id.isEmpty() || title.isEmpty()) continue;
            items.add(new Item(id, title,
                    first(row, "vod_pic", "pic", "cover", "poster"),
                    first(row, "vod_year", "year", "release_year"),
                    first(row, "vod_remarks", "remarks", "note"),
                    first(row, "vod_content", "content", "description", "synopsis"),
                    first(row, "vod_play_from", "play_from", "source_names"),
                    first(row, "vod_play_url", "play_url", "play_urls")));
        }
        return new Page(page, pageCount, limit, total, items);
    }

    /** Derives pagination when a CMS omits pagecount but reports total and limit. */
    static int inferPageCount(int total, int limit) {
        if (total <= 0 || limit <= 0) return 1;
        long pages = ((long) total + (long) limit - 1L) / (long) limit;
        return (int) Math.max(1L, Math.min((long) Integer.MAX_VALUE, pages));
    }

    private static int firstInt(JSONObject root, JSONObject data, JSONObject result,
                                 String key, int fallback) {
        if (root != null && root.has(key)) return root.optInt(key, fallback);
        if (data != null && data.has(key)) return data.optInt(key, fallback);
        if (result != null && result.has(key)) return result.optInt(key, fallback);
        return fallback;
    }

    private static String first(JSONObject object, String... keys) {
        for (String key : keys) {
            String value = object.optString(key, "").trim();
            if (!value.isEmpty() && !"null".equalsIgnoreCase(value)) return value;
        }
        return "";
    }

    private static String safe(String value) { return value == null ? "" : value.trim(); }
}
