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
        public final String area;
        public final String language;
        public final String typeName;

        Item(String id, String title, String posterUrl, String year, String remarks,
             String synopsis, String playFrom, String playUrl) {
            this(id,title,posterUrl,year,remarks,synopsis,playFrom,playUrl,"","","");
        }

        Item(String id, String title, String posterUrl, String year, String remarks,
             String synopsis, String playFrom, String playUrl,String area,String language,String typeName) {
            this.id = safe(id);
            this.title = safe(title);
            this.posterUrl = safe(posterUrl);
            this.year = safe(year);
            this.remarks = safe(remarks);
            this.synopsis = safe(synopsis);
            this.playFrom = safe(playFrom);
            this.playUrl = safe(playUrl);
            this.area = safe(area);
            this.language = safe(language);
            this.typeName = safe(typeName);
        }

        /** Presence of play metadata is not proof that the stream is currently playable. */
        public boolean hasPlayMetadata() { return !playUrl.isEmpty(); }

        /** Parsed multi-line playback choices; metadata remains distinct from playable verification. */
        public VodPlaybackSourceParser.Result parsePlaybackSources() {
            return VodPlaybackSourceParser.parse(playFrom, playUrl);
        }
    }

    /** Provider-owned category identity; IDs are never inferred from display names. */
    public static final class Category {
        public final String id;
        public final String name;
        Category(String id, String name) {
            this.id = safe(id);
            this.name = safe(name);
        }
    }

    public static final class Page {
        public final int page;
        public final int pageCount;
        public final int limit;
        public final int total;
        /** True only when the provider supplied enough pagination metadata to bound pages. */
        public final boolean pageCountDeclared;
        public final List<Item> items;

        Page(int page, int pageCount, int limit, int total, List<Item> items) {
            this(page, pageCount, limit, total, items, false);
        }

        Page(int page, int pageCount, int limit, int total, List<Item> items,
             boolean pageCountDeclared) {
            this.page = Math.max(1, page);
            this.pageCount = Math.max(1, pageCount);
            this.limit = Math.max(0, limit);
            this.total = Math.max(0, total);
            this.pageCountDeclared = pageCountDeclared;
            this.items = Collections.unmodifiableList(items);
        }
    }

    /** Extracts real provider category IDs from common MacCMS/T4 class arrays. */
    public static List<Category> parseCategories(String payload) throws org.json.JSONException {
        String value = payload == null ? "" : payload.trim();
        if (value.startsWith("<")) {
            try { return CmsVodXmlParser.parseCategories(value); }
            catch (Exception invalidXml) {
                throw new org.json.JSONException("Invalid or unsafe CMS XML categories: "
                        + invalidXml.getMessage());
            }
        }
        JSONObject root = new JSONObject(value.isEmpty() ? "{}" : value);
        JSONObject data = root.optJSONObject("data");
        JSONObject result = root.optJSONObject("result");
        JSONArray rows = root.optJSONArray("class");
        if (rows == null && data != null) rows = data.optJSONArray("class");
        if (rows == null && result != null) rows = result.optJSONArray("class");
        if (rows == null) return Collections.emptyList();
        ArrayList<Category> categories = new ArrayList<>();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            String id = first(row, "type_id", "typeId", "id");
            String name = first(row, "type_name", "typeName", "name");
            if (id.isEmpty() || name.isEmpty() || !seen.add(id)) continue;
            categories.add(new Category(id, name));
        }
        return Collections.unmodifiableList(categories);
    }

    /** Returns one exact provider category, or all clearly named movie subcategories. */
    public static List<String> findCategoryIds(List<Category> categories, String displayName) {
        String wanted = normalizeCategoryName(displayName);
        if (wanted.isEmpty() || categories == null) return Collections.emptyList();
        ArrayList<String> matchingIds = new ArrayList<>();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (Category category : categories) {
            if (category == null) continue;
            String providerName = normalizeCategoryName(category.name);
            // Include an exact parent category and its clearly named children.
            // Some CMS providers expose an empty parent plus populated genre IDs.
            if ((wanted.equals(providerName) || matchesBroadCategory(wanted, providerName))
                    && seen.add(category.id))
                matchingIds.add(category.id);
        }
        return matchingIds.isEmpty() ? Collections.<String>emptyList()
                : Collections.unmodifiableList(matchingIds);
    }

    /** Conservative Chinese category aliases for providers with different class names. */
    private static boolean matchesBroadCategory(String wanted, String providerName) {
        if (wanted == null || providerName == null || wanted.isEmpty() || providerName.isEmpty())
            return false;
        boolean documentary = providerName.contains("纪录") || providerName.contains("纪实")
                || providerName.contains("documentary") || providerName.contains("docu");
        boolean animation = providerName.contains("动画") || providerName.contains("动漫")
                || providerName.contains("番剧") || providerName.contains("anime")
                || providerName.contains("animation") || providerName.contains("cartoon");
        boolean variety = providerName.contains("综艺") || providerName.contains("真人秀")
                || providerName.contains("variety") || providerName.contains("reality")
                || providerName.contains("talkshow");
        if ("电影".equals(wanted))
            return !documentary && !animation && !variety
                    && (providerName.endsWith("电影") || providerName.contains("movie")
                    || providerName.contains("film") || providerName.contains("cinema")
                    || providerName.contains("feature") || isMovieGenre(providerName)
                    || (providerName.endsWith("片") && !providerName.contains("解说")));
        if ("电视剧".equals(wanted))
            return !documentary && !animation && !variety
                    && (providerName.endsWith("剧") || providerName.contains("电视剧")
                    || providerName.contains("连续剧") || providerName.contains("tvseries")
                    || providerName.contains("television") || providerName.contains("series"));
        if ("综艺".equals(wanted))
            return providerName.contains("综艺") || providerName.contains("真人秀")
                    || providerName.contains("variety") || providerName.contains("reality")
                    || providerName.contains("talkshow");
        if ("纪录片".equals(wanted))
            return providerName.contains("纪录片") || providerName.contains("纪录")
                    || providerName.contains("纪实") || providerName.contains("专题")
                    || providerName.contains("documentary") || providerName.contains("docu");
        if ("动漫".equals(wanted))
            return providerName.contains("动漫") || providerName.contains("动画")
                    || providerName.contains("番剧") || providerName.contains("卡通")
                    || providerName.contains("anime") || providerName.contains("animation")
                    || providerName.contains("cartoon");
        return false;
    }

    /** Matches a provider record's declared type name to the app's Chinese category. */
    /** Common CMS providers expose movie genres as bare class names, not only names ending in 片. */
    private static boolean isMovieGenre(String value) {
        String[] genres = {"动作", "喜剧", "科幻", "悬疑", "恐怖", "爱情", "战争", "犯罪",
                "冒险", "奇幻", "家庭", "青春", "历史", "武侠", "短片", "剧情",
                "灾难", "惊悚", "传记", "歌舞", "西部", "action", "comedy", "scifi",
                "sciencefiction", "mystery", "horror", "romance", "war", "crime",
                "adventure", "fantasy", "family", "history", "western", "thriller"};
        for (String genre : genres) {
            if (genre.equals(value) || (genre + "片").equals(value)
                    || (genre + "电影").equals(value)) return true;
        }
        return false;
    }

    public static boolean matchesDisplayCategory(String displayName, String providerTypeName) {
        String wanted = normalizeCategoryName(displayName);
        String actual = normalizeCategoryName(providerTypeName);
        return !wanted.isEmpty() && !actual.isEmpty()
                && (wanted.equals(actual) || matchesBroadCategory(wanted, actual));
    }

    /** Legacy single-ID lookup remains conservative when a broad category has many matches. */
    public static String findCategoryId(List<Category> categories, String displayName) {
        List<String> ids = findCategoryIds(categories, displayName);
        return ids.size() == 1 ? ids.get(0) : "";
    }

    private static String normalizeCategoryName(String value) {
        if (value == null) return "";
        return value.trim().replaceAll("\\s+", "").replace("·", "").replace("・", "")
                .replace("_", "").replace("-", "").toLowerCase(java.util.Locale.ROOT);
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
        boolean explicitPageCount = hasAny(root, data, result, "pagecount", "page_count");
        boolean totalAndLimit = hasAny(root, data, result, "total")
                && hasAny(root, data, result, "limit");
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
                    first(row, "vod_play_url", "play_url", "play_urls"),
                    first(row, "vod_area", "area", "country", "region", "vod_region"),
                    first(row, "vod_lang", "lang", "language", "vod_language"),
                    first(row, "type_name", "typeName", "category_name")));
        }
        return new Page(page, pageCount, limit, total, items,
                explicitPageCount || totalAndLimit);
    }

    /** Derives pagination when a CMS omits pagecount but reports total and limit. */
    static int inferPageCount(int total, int limit) {
        if (total <= 0 || limit <= 0) return 1;
        long pages = ((long) total + (long) limit - 1L) / (long) limit;
        return (int) Math.max(1L, Math.min((long) Integer.MAX_VALUE, pages));
    }

    private static boolean hasAny(JSONObject root, JSONObject data, JSONObject result,
                                  String... keys) {
        for (String key : keys) {
            if ((root != null && root.has(key)) || (data != null && data.has(key))
                    || (result != null && result.has(key))) return true;
        }
        return false;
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
