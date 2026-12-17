package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Parses public TVBox/CatVod catalogue JSON, including common CMS wrapper envelopes. */
public final class VodSpiderCatalogueParser {
    public static final class Category {
        public final String id;
        public final String name;
        Category(String id, String name) { this.id=id; this.name=name; }
    }

    public static final class Item {
        public final String id, title, poster, remarks, year, synopsis, typeName, playFrom, playUrl;
        Item(String id, String title, String poster, String remarks, String year,
             String synopsis, String typeName, String playFrom, String playUrl) {
            this.id=id; this.title=title; this.poster=poster; this.remarks=remarks;
            this.year=year; this.synopsis=synopsis; this.typeName=typeName;
            this.playFrom=playFrom; this.playUrl=playUrl;
        }
    }

    private VodSpiderCatalogueParser() {}

    public static List<Category> parseCategories(String payload) throws JSONException {
        JSONObject root = new JSONObject(payload == null ? "{}" : payload);
        JSONArray rows = findRows(root, "class", "classes", "categories");
        if (rows == null) return Collections.emptyList();
        ArrayList<Category> result = new ArrayList<>();
        for (int i=0; i<rows.length() && result.size()<128; i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            String id = first(row, "type_id", "id", "tid");
            String name = first(row, "type_name", "name", "title");
            if (!id.isEmpty() && !name.isEmpty()) result.add(new Category(id, name));
        }
        return Collections.unmodifiableList(result);
    }

    public static List<Item> parseItems(String payload) throws JSONException {
        JSONObject root = new JSONObject(payload == null ? "{}" : payload);
        JSONArray rows = findRows(root, "list", "videos", "vod_list", "items");
        if (rows == null) return Collections.emptyList();
        ArrayList<Item> result = new ArrayList<>();
        for (int i=0; i<rows.length() && result.size()<200; i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            String id = first(row, "vod_id", "id");
            String title = first(row, "vod_name", "title", "name");
            if (id.isEmpty() || title.isEmpty() || hasControls(id) || hasControls(title)
                    || id.length()>4096 || title.length()>512) continue;
            String poster = safeImageUrl(first(row, "vod_pic", "pic", "poster"));
            result.add(new Item(id, title, poster,
                    bounded(first(row, "vod_remarks", "remarks"), 256),
                    bounded(first(row, "vod_year", "year"), 32),
                    bounded(first(row, "vod_content", "content", "description"), 4096),
                    bounded(first(row, "type_name", "vod_type"), 128),
                    bounded(first(row, "vod_play_from", "play_from"), 4096),
                    bounded(first(row, "vod_play_url", "play_url"), 32768)));
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * TVBox-derived providers commonly wrap the familiar arrays in data/result,
     * and some return the item array directly as data. Limit envelope traversal
     * to three levels so malformed/cyclic-looking payload structures stay cheap.
     */
    private static JSONArray findRows(Object node, String... keys) {
        return findRows(node, keys, 0);
    }

    private static JSONArray findRows(Object node, String[] keys, int depth) {
        if (node instanceof JSONArray) return (JSONArray) node;
        if (!(node instanceof JSONObject) || depth > 3) return null;
        JSONObject object = (JSONObject) node;
        for (String key : keys) {
            JSONArray rows = object.optJSONArray(key);
            if (rows != null) return rows;
        }
        for (String envelope : new String[]{"data", "result", "payload"}) {
            Object nested = object.opt(envelope);
            if (nested instanceof JSONObject || nested instanceof JSONArray) {
                JSONArray rows = findRows(nested, keys, depth + 1);
                if (rows != null) return rows;
            }
        }
        return null;
    }

    public static Category matchCategory(List<Category> categories, String requested) {
        if (categories == null || categories.isEmpty() || requested == null) return null;
        String target = requested.trim();
        for (Category item : categories) if (target.equals(item.name)) return item;
        for (Category item : categories)
            if (item.name.contains(target) || target.contains(item.name)) return item;
        return null;
    }

    private static String first(JSONObject row, String... keys) {
        for (String key : keys) {
            Object value = row.opt(key);
            if (value instanceof String && !((String)value).trim().isEmpty())
                return ((String)value).trim();
            if (value instanceof Number || value instanceof Boolean) return String.valueOf(value);
        }
        return "";
    }

    private static String bounded(String value, int max) {
        if (value == null) return "";
        String clean = value.trim();
        return clean.length() > max ? clean.substring(0, max) : clean;
    }

    private static String safeImageUrl(String value) {
        try {
            URI uri = URI.create(value);
            String scheme = uri.getScheme();
            return uri.getHost()!=null && uri.getUserInfo()==null
                    && ("http".equalsIgnoreCase(scheme)||"https".equalsIgnoreCase(scheme))
                    ? value : "";
        } catch (RuntimeException invalid) { return ""; }
    }

    private static boolean hasControls(String value) {
        for (int i=0;i<value.length();i++) if (Character.isISOControl(value.charAt(i))) return true;
        return false;
    }
}
