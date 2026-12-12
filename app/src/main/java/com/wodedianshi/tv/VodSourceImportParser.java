package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** Parses user-pasted source batches and script-free TVBox-style site lists. */
public final class VodSourceImportParser {
    private VodSourceImportParser() {}

    public static final class Result {
        public final List<VodSourceDefinition> sources;
        public final List<String> rejected;

        Result(List<VodSourceDefinition> sources, List<String> rejected) {
            this.sources = sources;
            this.rejected = rejected;
        }
    }

    public static Result parse(String input) {
        LinkedHashMap<String, VodSourceDefinition> unique = new LinkedHashMap<>();
        ArrayList<String> rejected = new ArrayList<>();
        if (input == null || input.trim().isEmpty()) return new Result(new ArrayList<>(), rejected);
        String value = input.trim();
        if (value.startsWith("{") || value.startsWith("[")) {
            try {
                if (value.startsWith("[")) {
                    readArray(new JSONArray(value), unique, rejected);
                } else {
                    JSONObject root = new JSONObject(value);
                    JSONArray sources = root.optJSONArray("sources");
                    if (sources == null) sources = root.optJSONArray("sites");
                    if (sources != null) readArray(sources, unique, rejected);
                    else addObject(root, unique, rejected);
                }
            } catch (JSONException e) {
                rejected.add("配置 JSON 无法解析");
            }
        } else {
            String[] lines = value.split("[\\r\\n,;\\t]+");
            for (String line : lines) {
                String candidate = line.trim();
                if (candidate.isEmpty() || candidate.startsWith("#")) continue;
                add(candidate, "", unique, rejected);
            }
        }
        return new Result(new ArrayList<>(unique.values()), rejected);
    }

    private static void readArray(JSONArray array,
                                  LinkedHashMap<String, VodSourceDefinition> unique,
                                  List<String> rejected) {
        for (int i = 0; i < array.length(); i++) {
            Object item = array.opt(i);
            if (item instanceof JSONObject) addObject((JSONObject) item, unique, rejected);
            else if (item instanceof String) add((String) item, "", unique, rejected);
        }
    }

    private static void addObject(JSONObject object,
                                  LinkedHashMap<String, VodSourceDefinition> unique,
                                  List<String> rejected) {
        String name = first(object, "name", "key", "title");
        // TVBox spider/JAR/ext entries are intentionally not executed or imported.
        String api = first(object, "api", "url", "source");
        if (api.isEmpty()) {
            rejected.add(name.isEmpty() ? "跳过没有 api/url 的配置项" : name + "：没有 api/url");
            return;
        }
        String lower = api.toLowerCase(java.util.Locale.ROOT);
        if (lower.endsWith(".jar") || lower.contains("spider=") || lower.contains("javascript:")) {
            rejected.add(name + "：远程脚本或 JAR 不受支持");
            return;
        }
        add(api, name, unique, rejected);
    }

    private static String first(JSONObject object, String... keys) {
        for (String key : keys) {
            String value = object.optString(key, "").trim();
            if (!value.isEmpty()) return value;
        }
        return "";
    }

    private static void add(String url, String name,
                            LinkedHashMap<String, VodSourceDefinition> unique,
                            List<String> rejected) {
        try {
            VodSourceDefinition source = VodSourceDefinition.fromUrl(url, name);
            unique.putIfAbsent(source.id, source);
        } catch (RuntimeException e) {
            rejected.add(url + "：地址无效或协议不受支持");
        }
    }
}
