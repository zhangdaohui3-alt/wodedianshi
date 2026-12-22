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
                    if (sources == null) sources = root.optJSONArray("records");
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
            if (item instanceof JSONObject) {
                JSONObject record = (JSONObject) item;
                JSONObject site = record.optJSONObject("site");
                if (site != null) addCatalogRecord(record, site, unique, rejected);
                else addObject(record, unique, rejected);
            } else if (item instanceof String) add((String) item, "", unique, rejected);
            else rejected.add("跳过格式不正确的站点配置项");
        }
    }

    /** Extracts TVBox type=3 descriptors without admitting them to the CMS source registry. */
    public static List<VodSpiderSiteConfig> parseSpiderSites(String input) {
        ArrayList<VodSpiderSiteConfig> result = new ArrayList<>();
        if (input == null || input.trim().isEmpty()) return result;
        try {
            String value = input.trim();
            if (value.startsWith("[")) collectSpiderSites(new JSONArray(value), result);
            else if (value.startsWith("{")) {
                JSONObject root = new JSONObject(value);
                // CatVod config.json supports one shared top-level spider JAR.
                // Site-level jar takes precedence; preserve the inherited value
                // for csp_ entries so they can actually resolve their bytecode.
                String defaultJar = root.optString("spider", "");
                if (defaultJar.trim().isEmpty()) defaultJar = root.optString("jar", "");
                List<VodSpiderSiteConfig.ParserEndpoint> parsers =
                        VodSpiderSiteConfig.parseParsers(root.optJSONArray("parses"));
                // TVBox rules are global to the config and must travel with every
                // imported Spider descriptor, not merely survive descriptor copies.
                JSONArray topLevelRules = root.optJSONArray("rules");
                JSONArray sites = root.optJSONArray("sites");
                if (sites == null) sites = root.optJSONArray("sources");
                if (sites == null) sites = root.optJSONArray("records");
                if (sites != null) collectSpiderSites(sites, result, defaultJar, topLevelRules);
                else if (root.optInt("type", -1) == 3)
                    addSpiderSite(root, result, defaultJar, topLevelRules);
                if (!parsers.isEmpty()) {
                    for (int i=0;i<result.size();i++) result.set(i,result.get(i).withParsers(parsers));
                }
            }
        } catch (Exception ignored) {
            // Invalid or unsupported config is not executable and is not imported.
        }
        LinkedHashMap<String,VodSpiderSiteConfig> unique = new LinkedHashMap<>();
        for (VodSpiderSiteConfig site : result) unique.putIfAbsent(site.key + "|" + site.api + "|" + site.jar, site);
        return new ArrayList<>(unique.values());
    }

    /** Resolves relative shared/site JAR references against the fetched config URL. */
    public static List<VodSpiderSiteConfig> parseSpiderSites(String input, String configUrl) {
        List<VodSpiderSiteConfig> parsed = parseSpiderSites(input);
        if (configUrl == null || configUrl.trim().isEmpty()) return parsed;
        ArrayList<VodSpiderSiteConfig> resolved = new ArrayList<>();
        for (VodSpiderSiteConfig site : parsed) {
            String api = resolveConfigReference(site.api, configUrl);
            if (api == null) continue;
            String jar = site.jar;
            int marker = jar.toLowerCase(java.util.Locale.ROOT).indexOf(";md5;");
            String suffix = marker < 0 ? "" : jar.substring(marker);
            String reference = marker < 0 ? jar : jar.substring(0, marker);
            if (reference.startsWith("./") || reference.startsWith("../")) {
                String target = resolveConfigReference(reference, configUrl);
                if (target == null) continue;
                jar = target + suffix;
            }
            ArrayList<VodSpiderSiteConfig.ParserEndpoint> parsers=new ArrayList<>();
            for(VodSpiderSiteConfig.ParserEndpoint parser:site.parsers){
                String parserUrl=parser.url;
                // TVBox parser endpoints may be relative to the child repository's
                // config.json, just like the shared Spider JAR and site API.
                if((parser.type==0||parser.type==1||parser.type==4)
                        &&isRelativeConfigReference(parserUrl)){
                    parserUrl=resolveConfigReference(parserUrl,configUrl);
                    if(parserUrl==null)continue;
                }
                parsers.add(new VodSpiderSiteConfig.ParserEndpoint(parser.name,parserUrl,
                        parser.type,parser.flags,parser.headers,parser.ext,parser.click));
            }
            resolved.add(site.withJar(jar).withApi(api).withParsers(parsers));
        }
        return resolved;
    }

    private static boolean isRelativeConfigReference(String reference) {
        return reference!=null&&(reference.startsWith("./")||reference.startsWith("../"));
    }

    private static String resolveConfigReference(String reference, String configUrl) {
        if (reference == null || reference.trim().isEmpty()) return "";
        String value = reference.trim();
        if (!value.startsWith("./") && !value.startsWith("../")) return value;
        try {
            java.net.URI base = java.net.URI.create(configUrl);
            java.net.URI target = base.resolve(value).normalize();
            String scheme = target.getScheme();
            if (target.getHost() == null || target.getUserInfo() != null
                    || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) return null;
            return target.toString();
        } catch (RuntimeException invalid) { return null; }
    }
    private static void collectSpiderSites(JSONArray records, List<VodSpiderSiteConfig> result) {
        collectSpiderSites(records, result, "");
    }

    private static void collectSpiderSites(JSONArray records, List<VodSpiderSiteConfig> result,
                                           String defaultJar) {
        collectSpiderSites(records, result, defaultJar, null);
    }

    private static void collectSpiderSites(JSONArray records, List<VodSpiderSiteConfig> result,
                                           String defaultJar, JSONArray topLevelRules) {
        for (int i = 0; i < records.length(); i++) {
            JSONObject record = records.optJSONObject(i);
            if (record == null) continue;
            JSONObject site = record.optJSONObject("site");
            if (site != null) {
                if (site.optInt("type", -1) == 3) addSpiderSite(site, result, defaultJar, topLevelRules);
            } else if (record.optInt("type", -1) == 3) addSpiderSite(record, result, defaultJar, topLevelRules);
        }
    }

    private static void addSpiderSite(JSONObject site, List<VodSpiderSiteConfig> result) {
        addSpiderSite(site, result, "");
    }

    private static void addSpiderSite(JSONObject site, List<VodSpiderSiteConfig> result,
                                      String defaultJar) {
        addSpiderSite(site, result, defaultJar, null);
    }

    private static void addSpiderSite(JSONObject site, List<VodSpiderSiteConfig> result,
                                      String defaultJar, JSONArray topLevelRules) {
        try { result.add(VodSpiderSiteConfig.parse(site, defaultJar, topLevelRules)); }
        catch (RuntimeException invalid) { /* Reject malformed descriptors individually. */ }
    }

    /** Imports metadata-wrapped CMS catalog records, including adult-tagged catalogues. */
    private static void addCatalogRecord(JSONObject record, JSONObject site,
                                         LinkedHashMap<String, VodSourceDefinition> unique,
                                         List<String> rejected) {
        String name = first(record, "name", "id");
        String lifecycle = first(record, "lifecycle");
        if (!lifecycle.isEmpty() && !"active".equalsIgnoreCase(lifecycle)) {
            rejected.add((name.isEmpty() ? "站点" : name) + "：非 active 来源不自动导入");
            return;
        }
        String form = first(record, "form");
        if (!form.isEmpty() && !"cms_json".equalsIgnoreCase(form)
                && !"cms_xml".equalsIgnoreCase(form)) {
            rejected.add((name.isEmpty() ? "站点" : name) + "：目录格式不是受支持的 CMS JSON/XML");
            return;
        }
        addObject(site, unique, rejected);
    }

    private static void addObject(JSONObject object,
                                  LinkedHashMap<String, VodSourceDefinition> unique,
                                  List<String> rejected) {
        String name = first(object, "name", "key", "title");

        // Type 0/1 CMS and type 4 HTTP are distinct protocols. Type 3 requires remote code and stays rejected.
        Object rawType = object.opt("type");
        if (rawType != null && rawType != JSONObject.NULL) {
            int type;
            try {
                String encoded = String.valueOf(rawType).trim();
                type = Integer.parseInt(encoded);
            } catch (RuntimeException invalidType) {
                rejected.add((name.isEmpty() ? "站点" : name) + "：站点类型无效");
                return;
            }
            if (type != 0 && type != 1 && type != 4) {
                rejected.add((name.isEmpty() ? "站点" : name)
                        + "：暂不支持 TVBox type=" + type + "，目前只接入 XML type=0、JSON CMS type=1 与 HTTP type=4");
                return;
            }
        }

        String searchable = object.optString("searchable", "1").trim();
        if ("0".equals(searchable) || "false".equalsIgnoreCase(searchable)) {
            rejected.add((name.isEmpty() ? "站点" : name) + "：该站点未开放搜索");
            return;
        }

        String api = first(object, "api", "url", "source");
        if (api.isEmpty()) {
            rejected.add(name.isEmpty() ? "跳过没有 api/url 的配置项" : name + "：没有 api/url");
            return;
        }
        int siteType = -1;
        try {
            if (rawType != null && rawType != JSONObject.NULL)
                siteType = Integer.parseInt(String.valueOf(rawType).trim());
        } catch (RuntimeException ignored) { return; }
        VodSourceDefinition.Kind requestedKind = siteType == 0
                ? VodSourceDefinition.Kind.CMS_XML
                : siteType == 1 ? VodSourceDefinition.Kind.CMS_JSON
                : siteType == 4 ? VodSourceDefinition.Kind.T4_HTTP : null;
        Object rawExt = object.opt("ext");
        String extension = rawExt == null || rawExt == JSONObject.NULL ? ""
                : rawExt instanceof JSONObject || rawExt instanceof JSONArray
                    ? rawExt.toString() : String.valueOf(rawExt);
        java.util.Map<String,String> requestHeaders=parseRequestHeaders(object.opt("header"));
        String lower = api.toLowerCase(java.util.Locale.ROOT);
        String pathOnly = lower.split("[?#]", 2)[0];
        if (pathOnly.endsWith(".jar") || pathOnly.endsWith(".js")
                || pathOnly.endsWith(".py") || pathOnly.endsWith(".dex")
                || pathOnly.endsWith(".zip") || lower.contains("spider=")
                || lower.startsWith("javascript:")) {
            rejected.add(name + "：远程脚本或 JAR 不受支持");
            return;
        }
        add(api, name, unique, rejected, requestedKind, extension, requestHeaders);
    }


    private static java.util.Map<String,String> parseRequestHeaders(Object raw) {
        JSONObject headers = raw instanceof JSONObject ? (JSONObject) raw : null;
        if (headers == null && raw instanceof String) {
            try { headers = new JSONObject((String) raw); } catch (JSONException ignored) { }
        }
        if (headers == null) return java.util.Collections.emptyMap();
        java.util.LinkedHashMap<String,String> safe = new java.util.LinkedHashMap<>();
        JSONArray names = headers.names();
        if (names == null) return safe;
        for (int i=0; i<names.length() && safe.size()<32; i++) {
            String key=names.optString(i,"").trim();
            String value=headers.optString(key,"").trim();
            if (key.isEmpty() || key.length()>128 || value.isEmpty() || value.length()>4096
                    || !key.matches("[-A-Za-z0-9!#$%&'*+.^_|~]+")
                    || key.matches(".*[\\r\\n].*") || value.matches(".*[\\r\\n].*")) continue;
            safe.put(key,value);
        }
        return safe;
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
        add(url, name, unique, rejected, null, "");
    }

    private static void add(String url, String name,
                            LinkedHashMap<String, VodSourceDefinition> unique,
                            List<String> rejected, VodSourceDefinition.Kind requestedKind) {
        add(url, name, unique, rejected, requestedKind, "");
    }

    private static void add(String url, String name,
                            LinkedHashMap<String, VodSourceDefinition> unique,
                            List<String> rejected, VodSourceDefinition.Kind requestedKind,
                            String extension) {
        add(url, name, unique, rejected, requestedKind, extension, java.util.Collections.emptyMap());
    }

    private static void add(String url, String name,
                            LinkedHashMap<String, VodSourceDefinition> unique,
                            List<String> rejected, VodSourceDefinition.Kind requestedKind,
                            String extension, java.util.Map<String,String> requestHeaders) {
        try {
            VodSourceDefinition source = VodSourceDefinition.fromUrl(
                    url, name, requestedKind, extension, requestHeaders);
            if (source.kind == VodSourceDefinition.Kind.GITHUB_REPOSITORY) {
                rejected.add(name.isEmpty()
                        ? "GitHub 仓库主页不是可导入的影视源；请提供 raw JSON 或 M3U 文件地址"
                        : name + "：请提供 raw JSON 或 M3U 文件地址，不支持仓库主页");
                return;
            }
            unique.putIfAbsent(source.id, source);
        } catch (RuntimeException e) {
            rejected.add(url + "：地址无效或协议不受支持");
        }
    }
}
