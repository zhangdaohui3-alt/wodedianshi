package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Resolves URL-valued CatVod jx endpoints that return a media URL as text or JSON. */
public final class VodSpiderParserResolver {
    // Avoid turning a single playback request into an unbounded parser crawl.
    private static final int MAX_PARSER_ATTEMPTS = 4;
    private static final int MAX_PARSER_TIMEOUT_MS = 8000;

    public static final class Resolved {
        public final String url;
        public final Map<String, String> headers;
        public final String parserName;

        private Resolved(String url, Map<String, String> headers) {
            this(url, headers, "解析线路");
        }

        private Resolved(String url, Map<String, String> headers, String parserName) {
            this.url = url;
            this.headers = Collections.unmodifiableMap(new LinkedHashMap<>(headers));
            this.parserName = parserName == null || parserName.trim().isEmpty()
                    ? "解析线路" : parserName.trim();
        }
    }

    private VodSpiderParserResolver() {}

    public static Resolved resolve(VodSpiderProtocol.PlayResult play,
                                   Map<String, String> requestHeaders,
                                   int timeoutSeconds) throws Exception {
        return resolve(play, requestHeaders, timeoutSeconds, Collections.emptyList());
    }

    /** Returns every distinct playable result from the Spider JX and configured parser pool. */
    public static java.util.List<Resolved> resolveAll(VodSpiderProtocol.PlayResult play,
                                   Map<String, String> requestHeaders,
                                   int timeoutSeconds,
                                   java.util.List<VodSpiderSiteConfig.ParserEndpoint> configuredParsers)
            throws Exception {
        if (play == null || play.kind != VodSpiderProtocol.PlayKind.NEEDS_PARSER)
            throw new IllegalArgumentException("Spider playback result does not require a parser");
        if (play.qualities.isEmpty())
            throw new IOException("Spider解析请求缺少待解析的网页地址");
        String pageUrl = play.qualities.get(Math.max(0, Math.min(play.selectedQuality,
                play.qualities.size() - 1))).url;
        java.util.ArrayList<VodSpiderSiteConfig.ParserEndpoint> candidates =
                selectCandidates(play, configuredParsers);
        if (candidates.isEmpty())
            throw new IOException("Spider要求TVBox解析器列表；当前来源没有可用的HTTP解析地址");
        int timeoutMs = Math.min(MAX_PARSER_TIMEOUT_MS, Math.max(500, timeoutSeconds * 1000));
        IOException lastFailure = null;
        java.util.ArrayList<Resolved> routes = new java.util.ArrayList<>();
        java.util.HashSet<String> seenEndpoints = new java.util.HashSet<>();
        int attempts = 0;
        for (VodSpiderSiteConfig.ParserEndpoint candidate : candidates) {
            if (attempts >= MAX_PARSER_ATTEMPTS) break;
            if (candidate == null || !isHttpUrlTemplate(candidate.url)) continue;
            attempts++;
            try {
                String requestUrl = buildRequestUrl(candidate.url, pageUrl);
                LinkedHashMap<String,String> parserHeaders = new LinkedHashMap<>();
                if (requestHeaders != null) parserHeaders.putAll(requestHeaders);
                // playerContent headers can be required to open the VIP page and must
                // accompany the parser request, not merely the final media playback.
                if (play.headers != null) parserHeaders.putAll(play.headers);
                // Endpoint-specific credentials and Referer take precedence for this hop.
                parserHeaders.putAll(candidate.headers);
                VodSpiderHttpClient.Response response = VodSpiderHttpClient.getFollowingRedirects(
                        requestUrl, parserHeaders, timeoutMs, 2 * 1024 * 1024);
                if (response.statusCode < 200 || response.statusCode >= 300) {
                    lastFailure = new IOException(candidate.name + " 返回HTTP " + response.statusCode);
                    continue;
                }
                java.util.List<Resolved> parsedRoutes = parseResponses(response.bodyUtf8());
                if (parsedRoutes.isEmpty()) {
                    lastFailure = new IOException(candidate.name + " 返回网页内容，未提取到媒体地址");
                    continue;
                }
                for (Resolved parsed : parsedRoutes) {
                    String endpoint = routeIdentity(parsed);
                    if (!seenEndpoints.add(endpoint)) continue;
                    LinkedHashMap<String,String> headers = new LinkedHashMap<>();
                    if (requestHeaders != null) headers.putAll(requestHeaders);
                    if (play.headers != null) headers.putAll(play.headers);
                    headers.putAll(parsed.headers);
                    routes.add(new Resolved(parsed.url, headers, candidate.name));
                }
                // The first parser that returns playable media is enough to start playback.
                // Do not serialize every configured parser before showing the first frame;
                // the returned media URLs from this response remain available as failover routes.
                if (!routes.isEmpty()) return Collections.unmodifiableList(routes);
            } catch (Exception failure) {
                lastFailure = failure instanceof IOException
                        ? (IOException) failure : new IOException(candidate.name + " 解析失败", failure);
            }
        }
        if (!routes.isEmpty()) return Collections.unmodifiableList(routes);
        if (lastFailure != null)
            throw new IOException("TVBox解析器列表均未返回可播放地址：" + lastFailure.getMessage(), lastFailure);
        throw new IOException("TVBox解析器列表没有有效的HTTP(S)解析地址");
    }

    public static Resolved resolve(VodSpiderProtocol.PlayResult play,
                                   Map<String, String> requestHeaders,
                                   int timeoutSeconds,
                                   java.util.List<VodSpiderSiteConfig.ParserEndpoint> configuredParsers)
            throws Exception {
        return resolveAll(play, requestHeaders, timeoutSeconds, configuredParsers).get(0);
    }

    static java.util.ArrayList<VodSpiderSiteConfig.ParserEndpoint> selectCandidates(
            VodSpiderProtocol.PlayResult play,
            java.util.List<VodSpiderSiteConfig.ParserEndpoint> configuredParsers) {
        java.util.ArrayList<VodSpiderSiteConfig.ParserEndpoint> candidates=new java.util.ArrayList<>();
        String explicit=play==null||play.parser==null?"":play.parser.trim();
        if(isHttpUrlTemplate(explicit)){
            // Try the Spider's own JX endpoint first, then compatible configured
            // HTTP parsers as recovery alternatives if that endpoint is down.
            candidates.add(new VodSpiderSiteConfig.ParserEndpoint("Spider JX",explicit,1));
        }
        if(explicit.isEmpty()||"1".equals(explicit)||"true".equalsIgnoreCase(explicit)
                ||isHttpUrlTemplate(explicit)){
            if(configuredParsers!=null)for(VodSpiderSiteConfig.ParserEndpoint parser:configuredParsers) {
                // TVBox type 1 is the HTTP JSON contract handled here.
                // type 0 needs WebView sniffing; types 2/3 need JAR extensions; type 4 aggregates.
                if(parser==null||parser.type!=1||!isHttpUrlTemplate(parser.url))continue;
                if(!parser.flags.isEmpty()&&!parser.flags.contains(play.flag))continue;
                if(isHttpUrlTemplate(explicit)&&explicit.equals(parser.url))continue;
                candidates.add(parser);
            }
        }
        return candidates;
    }
    /** Resolve a T4 API response that explicitly supplies its own HTTP jx endpoint. */
    public static Resolved resolveEndpoint(String parserUrl,String pageUrl,
                                           Map<String,String> requestHeaders,
                                           int timeoutSeconds) throws Exception {
        String requestUrl=buildRequestUrl(parserUrl,pageUrl);
        int timeoutMs=Math.min(15000,Math.max(500,timeoutSeconds*1000));
        VodSpiderHttpClient.Response response=VodSpiderHttpClient.getFollowingRedirects(
                requestUrl,requestHeaders,timeoutMs,2*1024*1024);
        if(response.statusCode<200||response.statusCode>=300)
            throw new IOException("T4外部解析器返回HTTP "+response.statusCode);
        Resolved parsed=parseResponse(response.bodyUtf8());
        if(parsed==null)throw new IOException("T4外部解析器未返回可播放媒体地址");
        LinkedHashMap<String,String> headers=new LinkedHashMap<>();
        if(requestHeaders!=null)headers.putAll(requestHeaders);
        headers.putAll(parsed.headers);
        return new Resolved(parsed.url,headers);
    }

    static String buildRequestUrl(String parser, String mediaPageUrl) throws Exception {
        if (!isHttpUrlTemplate(parser) || !isHttpUrl(mediaPageUrl))
            throw new IllegalArgumentException("parser and media page must be HTTP(S) URLs");
        String encoded = URLEncoder.encode(mediaPageUrl, "UTF-8");
        String value = parser.trim();
        if (value.contains("{url}")) value = value.replace("{url}", encoded);
        else if (value.contains("%s")) value = value.replace("%s", encoded);
        else if (value.endsWith("=")) value += encoded;
        else if (value.endsWith("?") || value.endsWith("&")) value += "url=" + encoded;
        else value += (value.contains("?") ? "&" : "?") + "url=" + encoded;
        URI uri = URI.create(value);
        if (uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null
                || !("http".equalsIgnoreCase(uri.getScheme())
                || "https".equalsIgnoreCase(uri.getScheme())))
            throw new IllegalArgumentException("invalid Spider parser endpoint");
        return uri.toString();
    }

    static Resolved parseResponse(String raw) throws Exception {
        java.util.List<Resolved> routes = parseResponses(raw);
        return routes.isEmpty() ? null : routes.get(0);
    }

    /** Extracts every distinct HTTP media URL from common parser JSON envelopes. */
    static java.util.List<Resolved> parseResponses(String raw) throws Exception {
        if (raw == null) return Collections.emptyList();
        String body = raw.trim();
        if (isHttpUrl(body))
            return Collections.singletonList(new Resolved(body, Collections.emptyMap()));
        Object value;
        try { value = new JSONTokener(body).nextValue(); }
        catch (JSONException invalid) { return Collections.emptyList(); }
        java.util.ArrayList<Resolved> extracted = new java.util.ArrayList<>();
        collectPlayable(value, 0, Collections.<String,String>emptyMap(), extracted);
        // Parser payloads often repeat the same URL at root and inside data/list.
        // Keep the first occurrence so its nearest, most-specific headers win.
        java.util.LinkedHashMap<String,Resolved> distinct = new java.util.LinkedHashMap<>();
        for (Resolved route : extracted) {
            if (route != null && isHttpUrl(route.url)) distinct.putIfAbsent(routeIdentity(route), route);
        }
        return Collections.unmodifiableList(new java.util.ArrayList<>(distinct.values()));
    }

    /** URL alone is not a sufficient identity: the same CDN URL may require different auth headers. */
    private static String routeIdentity(Resolved route) {
        java.util.TreeMap<String, String> normalized = new java.util.TreeMap<>();
        for (Map.Entry<String, String> entry : route.headers.entrySet()) {
            normalized.put(entry.getKey().toLowerCase(java.util.Locale.ROOT), entry.getValue());
        }
        return SourceSelectionPolicy.endpointKey(route.url) + "\\n" + normalized.toString();
    }

    private static void collectPlayable(Object value, int depth,
                                         Map<String,String> inheritedHeaders,
                                         java.util.List<Resolved> routes) throws Exception {
        if (depth > 5 || value == null || routes.size() >= 16) return;
        if (value instanceof String) {
            String text = ((String) value).trim();
            if (isHttpUrl(text)) {
                routes.add(new Resolved(text, inheritedHeaders));
            } else if (text.startsWith("{") || text.startsWith("[")) {
                try { collectPlayable(new JSONTokener(text).nextValue(), depth + 1,
                        inheritedHeaders, routes); }
                catch (JSONException ignored) { }
            }
            return;
        }
        if (value instanceof JSONArray) {
            JSONArray array = (JSONArray) value;
            for (int i = 0; i < array.length() && routes.size() < 16; i++)
                collectPlayable(array.opt(i), depth + 1, inheritedHeaders, routes);
            return;
        }
        if (!(value instanceof JSONObject)) return;
        JSONObject object = (JSONObject) value;
        LinkedHashMap<String,String> headers = new LinkedHashMap<>(inheritedHeaders);
        headers.putAll(parseHeaders(object));
        String url = firstUrl(object, "url", "playUrl", "play_url", "src");
        if (isHttpUrl(url)) routes.add(new Resolved(url, headers));
        for (String key : new String[]{"data", "result", "info", "response", "list", "urls"}) {
            if (routes.size() >= 16) break;
            Object nested = object.opt(key);
            if (nested != null)
                collectPlayable(nested, depth + 1, headers, routes);
        }
    }

    private static String firstUrl(JSONObject object, String... keys) {
        for (String key : keys) {
            Object value = object.opt(key);
            if (value instanceof String && isHttpUrl((String) value)) return ((String) value).trim();
        }
        return "";
    }

    private static Map<String, String> parseHeaders(JSONObject object) {
        LinkedHashMap<String, String> result = new LinkedHashMap<>();
        for (String key : new String[]{"header", "headers"}) {
            Object raw = object.opt(key);
            JSONObject headers = raw instanceof JSONObject ? (JSONObject) raw : null;
            if (headers == null && raw instanceof String) {
                try { headers = new JSONObject((String) raw); } catch (JSONException ignored) { }
            }
            if (headers == null) continue;
            JSONArray names = headers.names();
            if (names == null) continue;
            for (int i = 0; i < names.length() && result.size() < 32; i++) {
                String name = names.optString(i, "").trim();
                String value = headers.optString(name, "");
                if (name.matches("[-A-Za-z0-9!#$%&'*+.^_|~]{1,128}")
                        && value.length() <= 4096 && !hasControl(name) && !hasControl(value))
                    result.put(name, value);
            }
        }
        return result;
    }

    private static boolean isHttpUrlTemplate(String value) {
        if (value == null) return false;
        return isHttpUrl(value.replace("{url}", "placeholder").replace("%s", "placeholder"));
    }

    private static boolean isHttpUrl(String value) {
        if (value == null || value.trim().isEmpty()) return false;
        try {
            URI uri = URI.create(value.trim());
            String scheme = uri.getScheme();
            return uri.getHost() != null && uri.getUserInfo() == null
                    && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme));
        } catch (RuntimeException invalid) { return false; }
    }

    private static boolean hasControl(String value) {
        for (int i = 0; i < value.length(); i++) if (Character.isISOControl(value.charAt(i))) return true;
        return false;
    }
}