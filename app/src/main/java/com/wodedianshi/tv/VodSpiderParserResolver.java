package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** Resolves TVBox type-0 WebView, type-1 JSON, type-2/3 JAR, and type-4 aggregate parsers. */
public final class VodSpiderParserResolver {
    public static final class Resolved {
        public final String url;
        public final Map<String, String> headers;

        Resolved(String url, Map<String, String> headers) {
            this.url = url;
            this.headers = Collections.unmodifiableMap(new LinkedHashMap<>(headers));
        }
    }

    private VodSpiderParserResolver() {}

    public static Resolved resolve(VodSpiderProtocol.PlayResult play,
                                   Map<String, String> requestHeaders,
                                   int timeoutSeconds) throws Exception {
        return resolve(play,requestHeaders,timeoutSeconds,Collections.emptyList());
    }

    /** Uses the Spider's explicit jx endpoint first, then its imported TVBox parses list. */
    public static Resolved resolve(VodSpiderProtocol.PlayResult play,
                                   Map<String, String> requestHeaders,
                                   int timeoutSeconds,
                                   java.util.List<VodSpiderSiteConfig.ParserEndpoint> configuredParsers)
            throws Exception {
        return resolve(play,requestHeaders,timeoutSeconds,configuredParsers,null);
    }

    /** Resolves HTTP JSON, JAR extension, and hidden-WebView parser candidates. */
    public static Resolved resolve(VodSpiderProtocol.PlayResult play,
                                   Map<String, String> requestHeaders,
                                   int timeoutSeconds,
                                   java.util.List<VodSpiderSiteConfig.ParserEndpoint> configuredParsers,
                                   VodSpiderRuntime runtime) throws Exception {
        return resolve(play,requestHeaders,timeoutSeconds,configuredParsers,runtime,null,null);
    }

    public static Resolved resolve(VodSpiderProtocol.PlayResult play,
                                   Map<String, String> requestHeaders,
                                   int timeoutSeconds,
                                   java.util.List<VodSpiderSiteConfig.ParserEndpoint> configuredParsers,
                                   VodSpiderRuntime runtime,android.app.Activity activity,
                                   VodSpiderSiteConfig site) throws Exception {
        if (play == null || play.kind != VodSpiderProtocol.PlayKind.NEEDS_PARSER)
            throw new IllegalArgumentException("Spider playback result does not require a parser");
        if (play.qualities.isEmpty())
            throw new IOException("Spider解析请求缺少待解析的网页地址");
        String pageUrl = play.qualities.get(Math.max(0, Math.min(play.selectedQuality,
                play.qualities.size() - 1))).url;
        java.util.ArrayList<VodSpiderSiteConfig.ParserEndpoint> candidates =
                selectCandidates(play,configuredParsers);
        if (candidates.isEmpty())
            throw new IOException("Spider要求TVBox解析器列表；当前来源没有可用的兼容解析器");
        int timeoutMs = Math.min(15000, Math.max(500, timeoutSeconds * 1000));
        IOException lastFailure = null;
        for (VodSpiderSiteConfig.ParserEndpoint candidate : candidates) {
            if (candidate == null) continue;
            try {
                if(candidate.type==2||candidate.type==3){
                    if(runtime==null)throw new IOException("当前Spider运行时未提供JAR扩展解析能力");
                    String payload=runtime.parseExtended(candidate.type,candidate.url,candidate.name,
                            play.flag,pageUrl,configuredParsers);
                    VodSpiderProtocol.PlayResult extensionResult=
                            VodSpiderProtocol.parsePlayerContent(payload);
                    if(extensionResult.kind==VodSpiderProtocol.PlayKind.NEEDS_PARSER)
                        throw new IOException(candidate.name+" 仍要求网页嗅探，当前解析器没有返回直链");
                    Resolved extended=extensionResult.kind==VodSpiderProtocol.PlayKind.DIRECT
                            ?new Resolved(extensionResult.url,extensionResult.headers)
                            :parseResponse(payload);
                    if(extended==null)throw new IOException(candidate.name+" 未返回有效媒体地址");
                    return new Resolved(extended.url,VodRequestHeaders.merge(requestHeaders,extended.headers));
                }
                if(candidate.type==4){
                    return resolveAggregateJson(play.flag,pageUrl,requestHeaders,timeoutSeconds,
                            configuredParsers,runtime,activity,site,play.click);
                }
                if(candidate.type==0&&isHttpUrlTemplate(candidate.url)){
                    String click=!candidate.click.isEmpty()?candidate.click:
                            (site!=null&&!site.click.isEmpty()?site.click:play.click);
                    List<VodSpiderSiteConfig.SniffRule> rules=site==null
                            ?Collections.emptyList():site.rules;
                    return VodSpiderWebResolver.resolve(activity,buildWebParseUrl(candidate.url,pageUrl),
                            VodRequestHeaders.merge(requestHeaders,candidate.headers),click,
                            rules,timeoutSeconds,runtime);
                }
                if(candidate.type!=1||!isHttpUrlTemplate(candidate.url))continue;
                String requestUrl = buildRequestUrl(candidate.url,pageUrl);
                Map<String,String> parserHeaders=VodRequestHeaders.merge(requestHeaders,candidate.headers);
                VodSpiderHttpClient.Response response = VodSpiderHttpClient.getFollowingRedirects(
                        requestUrl,parserHeaders,timeoutMs,2*1024*1024);
                if (response.statusCode < 200 || response.statusCode >= 300) {
                    lastFailure = new IOException(candidate.name+" 返回HTTP "+response.statusCode);
                    continue;
                }
                Resolved resolved = parseResponse(response.bodyUtf8());
                if (resolved == null) {
                    lastFailure = new IOException(candidate.name+" 返回网页内容，未提取到媒体地址");
                    continue;
                }
                return new Resolved(resolved.url,VodRequestHeaders.merge(requestHeaders,resolved.headers));
            } catch (Exception failure) {
                lastFailure = failure instanceof IOException
                        ? (IOException)failure : new IOException(candidate.name+" 解析失败",failure);
            }
        }
        if (lastFailure != null) throw new IOException("TVBox解析器列表均未返回可播放地址："+lastFailure.getMessage(),lastFailure);
        throw new IOException("TVBox解析器列表没有有效的HTTP(S)解析地址");
    }

    static java.util.ArrayList<VodSpiderSiteConfig.ParserEndpoint> selectCandidates(
            VodSpiderProtocol.PlayResult play,
            java.util.List<VodSpiderSiteConfig.ParserEndpoint> configuredParsers) {
        java.util.ArrayList<VodSpiderSiteConfig.ParserEndpoint> candidates=new java.util.ArrayList<>();
        String explicit=play==null||play.parser==null?"":play.parser.trim();
        String namedParser="";
        String explicitEndpoint=explicit;
        boolean explicitWeb=explicit.startsWith("web:");
        if(explicit.startsWith("json:")) explicitEndpoint=explicit.substring(5).trim();
        else if(explicitWeb) explicitEndpoint=explicit.substring(4).trim();
        else if(explicit.startsWith("parse:")){
            namedParser=explicit.substring(6).trim();
            explicitEndpoint="";
        }
        if(explicitWeb&&isHttpUrlTemplate(explicitEndpoint)){
            candidates.add(new VodSpiderSiteConfig.ParserEndpoint("Spider Web",explicitEndpoint,0));
        }else if(isHttpUrlTemplate(explicitEndpoint)){
            // A Spider-supplied jx/json endpoint takes priority; configured
            // parsers remain ordered fallbacks when the endpoint is unavailable.
            candidates.add(new VodSpiderSiteConfig.ParserEndpoint(
                    explicit.startsWith("json:")?"Spider JSON":"Spider JX",explicitEndpoint,1));
        }
        boolean allowConfiguredFallback=explicit.isEmpty()||"1".equals(explicit)
                ||"true".equalsIgnoreCase(explicit)||isHttpUrlTemplate(explicitEndpoint)
                ||explicitWeb||!namedParser.isEmpty();
        if(configuredParsers!=null){
            // A named parser may be an HTTP JSON endpoint or a JAR extension.
            if(!namedParser.isEmpty())for(VodSpiderSiteConfig.ParserEndpoint parser:configuredParsers){
                if(!isSupportedCandidate(parser,play.flag))continue;
                if(parser.name.equalsIgnoreCase(namedParser)) candidates.add(parser);
            }
            if(allowConfiguredFallback){
                // TVBox type-2/3 extensions run first; compatible HTTP JSON endpoints are fallbacks.
                for(int pass=0;pass<4;pass++)for(VodSpiderSiteConfig.ParserEndpoint parser:configuredParsers){
                    if(!isSupportedCandidate(parser,play.flag))continue;
                    boolean extension=parser.type==2||parser.type==3;
                    if(pass==0&&!extension||pass==1&&parser.type!=4
                            ||pass==2&&parser.type!=0||pass==3&&parser.type!=1)continue;
                    boolean alreadyAdded=false;
                    for(VodSpiderSiteConfig.ParserEndpoint existing:candidates)
                        if(existing.name.equalsIgnoreCase(parser.name)
                                &&existing.type==parser.type&&existing.url.equals(parser.url)) {
                            alreadyAdded=true; break;
                        }
                    if(!alreadyAdded)candidates.add(parser);
                }
            }
        }
        return candidates;
    }
    /** TVBox type-4 "super parse": race compatible JSON parsers and keep the first valid URL. */
    private static Resolved resolveAggregateJson(String flag,String pageUrl,
            Map<String,String> requestHeaders,int timeoutSeconds,
            java.util.List<VodSpiderSiteConfig.ParserEndpoint> configuredParsers,
            VodSpiderRuntime runtime,android.app.Activity activity,VodSpiderSiteConfig site,
            String resultClick) throws Exception {
        java.util.ArrayList<VodSpiderSiteConfig.ParserEndpoint> endpoints=new java.util.ArrayList<>();
        if(configuredParsers!=null)for(VodSpiderSiteConfig.ParserEndpoint parser:configuredParsers)
            if(parser!=null&&(parser.type==0||parser.type==1)
                    &&isHttpUrlTemplate(parser.url)
                    &&(parser.flags.isEmpty()||parser.flags.contains(flag))
                    &&(parser.type!=0||activity!=null))endpoints.add(parser);
        if(endpoints.isEmpty())throw new IOException("聚合解析没有匹配的网页或HTTP JSON解析器");
        int timeoutMs=Math.min(15000,Math.max(500,timeoutSeconds*1000));
        ExecutorService executor=Executors.newFixedThreadPool(Math.min(4,endpoints.size()));
        CompletionService<Resolved> completion=new ExecutorCompletionService<>(executor);
        java.util.ArrayList<Future<Resolved>> futures=new java.util.ArrayList<>();
        try{
            for(VodSpiderSiteConfig.ParserEndpoint endpoint:endpoints){
                if(endpoint.type==1)
                    futures.add(completion.submit(()->resolveJsonEndpoint(endpoint,pageUrl,requestHeaders,timeoutMs)));
                else{
                    String click=!endpoint.click.isEmpty()?endpoint.click:
                            (site!=null&&!site.click.isEmpty()?site.click:resultClick);
                    List<VodSpiderSiteConfig.SniffRule> rules=site==null
                            ?Collections.emptyList():site.rules;
                    futures.add(completion.submit(()->VodSpiderWebResolver.resolve(activity,
                            buildWebParseUrl(endpoint.url,pageUrl),VodRequestHeaders.merge(requestHeaders,endpoint.headers),
                            click,rules,timeoutSeconds,runtime)));
                }
            }
            long deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(timeoutMs);
            IOException lastFailure=null;
            for(int completed=0;completed<futures.size();completed++){
                long remaining=deadline-System.nanoTime();
                if(remaining<=0L)break;
                Future<Resolved> ready=completion.poll(remaining,TimeUnit.NANOSECONDS);
                if(ready==null)break;
                try{return ready.get();}
                catch(ExecutionException failure){
                    Throwable cause=failure.getCause();
                    lastFailure=cause instanceof IOException?(IOException)cause:
                            new IOException("聚合解析候选失败",cause);
                }
            }
            if(lastFailure!=null)throw new IOException("聚合解析未找到可用线路："+lastFailure.getMessage(),lastFailure);
            throw new IOException("聚合解析超时或没有返回有效媒体地址");
        }finally{
            for(Future<Resolved> future:futures)future.cancel(true);
            executor.shutdownNow();
        }
    }

    private static Resolved resolveJsonEndpoint(VodSpiderSiteConfig.ParserEndpoint endpoint,
            String pageUrl,Map<String,String> requestHeaders,int timeoutMs) throws Exception {
        String requestUrl=buildRequestUrl(endpoint.url,pageUrl);
        Map<String,String> parserHeaders=VodRequestHeaders.merge(requestHeaders,endpoint.headers);
        VodSpiderHttpClient.Response response=VodSpiderHttpClient.getFollowingRedirects(
                requestUrl,parserHeaders,timeoutMs,2*1024*1024);
        if(response.statusCode<200||response.statusCode>=300)
            throw new IOException(endpoint.name+" 返回HTTP "+response.statusCode);
        Resolved parsed=parseResponse(response.bodyUtf8());
        if(parsed==null)throw new IOException(endpoint.name+" 未返回可播放地址");
        return new Resolved(parsed.url,VodRequestHeaders.merge(requestHeaders,parsed.headers));
    }

    static String buildWebParseUrl(String parser,String pageUrl) throws Exception {
        if(!isHttpUrlTemplate(parser)||!isHttpUrl(pageUrl))
            throw new IllegalArgumentException("web parser and page must be HTTP(S)");
        String value=parser.trim();
        String encoded=URLEncoder.encode(pageUrl,"UTF-8");
        if(value.contains("{url}"))return value.replace("{url}",encoded);
        if(value.contains("%s"))return value.replace("%s",encoded);
        // Match CatVod ParseJob.startWeb: type-0 parser URL is concatenated with the page URL.
        return value+pageUrl;
    }

    private static boolean isSupportedCandidate(VodSpiderSiteConfig.ParserEndpoint parser,String flag){
        if(parser==null)return false;
        if(!parser.flags.isEmpty()&&!parser.flags.contains(flag))return false;
        if(parser.type==0||parser.type==1)return isHttpUrlTemplate(parser.url);
        if(parser.type==2||parser.type==3)return parser.url.matches("[A-Za-z0-9_$.-]{1,128}");
        if(parser.type==4)return parser.url.isEmpty()||isHttpUrlTemplate(parser.url);
        return false;
    }

    /** Type-2 Json parser receives every configured type-1 parser as name -> extUrl. */
    static LinkedHashMap<String,String> buildJsonExtMap(
            java.util.List<VodSpiderSiteConfig.ParserEndpoint> parsers) {
        LinkedHashMap<String,String> result=new LinkedHashMap<>();
        if(parsers==null)return result;
        for(VodSpiderSiteConfig.ParserEndpoint parser:parsers)
            if(parser!=null&&parser.type==1&&isHttpUrlTemplate(parser.url))
                result.put(parser.name,parserExtUrl(parser));
        return result;
    }

    /** Type-3 Mix parser receives all parser descriptors as name -> {type,ext,url}. */
    static LinkedHashMap<String,HashMap<String,String>> buildJsonMixMap(
            java.util.List<VodSpiderSiteConfig.ParserEndpoint> parsers) {
        LinkedHashMap<String,HashMap<String,String>> result=new LinkedHashMap<>();
        if(parsers==null)return result;
        for(VodSpiderSiteConfig.ParserEndpoint parser:parsers){
            if(parser==null)continue;
            HashMap<String,String> item=new HashMap<>();
            item.put("type",String.valueOf(parser.type));
            item.put("ext",parserExtJson(parser));
            item.put("url",parser.url);
            result.put(parser.name,item);
        }
        return result;
    }

    static String parserExtJson(VodSpiderSiteConfig.ParserEndpoint parser){
        JSONObject ext=new JSONObject();
        try{
            if(parser!=null&&!parser.flags.isEmpty())ext.put("flag",new JSONArray(parser.flags));
            if(parser!=null&&!parser.headers.isEmpty())ext.put("header",new JSONObject(parser.headers));
        }catch(JSONException ignored){ }
        return ext.toString();
    }

    static String parserExtUrl(VodSpiderSiteConfig.ParserEndpoint parser){
        String url=parser==null?"":parser.url;
        String ext=parserExtJson(parser);
        if(ext.equals("{}"))return url;
        int query=url.indexOf('?');
        if(query<0)return url;
        String encoded=android.util.Base64.encodeToString(ext.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                android.util.Base64.URL_SAFE|android.util.Base64.NO_WRAP);
        return url.substring(0,query+1)+"cat_ext="+encoded+"&"+url.substring(query+1);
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
        return new Resolved(parsed.url,VodRequestHeaders.merge(requestHeaders,parsed.headers));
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
        if (raw == null) return null;
        String body = raw.trim();
        if (isHttpUrl(body)) return new Resolved(body, Collections.emptyMap());
        Object value;
        try { value = new JSONTokener(body).nextValue(); }
        catch (JSONException invalid) { return null; }
        return findPlayable(value, 0);
    }

    private static Resolved findPlayable(Object value, int depth) throws Exception {
        if (depth > 5 || value == null) return null;
        if (value instanceof String) {
            String text = ((String) value).trim();
            if (isHttpUrl(text)) return new Resolved(text, Collections.emptyMap());
            if (text.startsWith("{") || text.startsWith("[")) {
                try { return findPlayable(new JSONTokener(text).nextValue(), depth + 1); }
                catch (JSONException ignored) { return null; }
            }
            return null;
        }
        if (value instanceof JSONArray) {
            JSONArray array = (JSONArray) value;
            for (int i = 0; i < array.length(); i++) {
                Resolved found = findPlayable(array.opt(i), depth + 1);
                if (found != null) return found;
            }
            return null;
        }
        if (!(value instanceof JSONObject)) return null;
        JSONObject object = (JSONObject) value;
        String url = firstUrl(object, "url", "playUrl", "play_url", "src");
        if (isHttpUrl(url)) return new Resolved(url, parseHeaders(object));
        for (String key : new String[]{"data", "result", "info", "response"}) {
            Object nested = object.opt(key);
            Resolved found = findPlayable(nested, depth + 1);
            if (found != null) {
                return new Resolved(found.url,VodRequestHeaders.merge(found.headers,parseHeaders(object)));
            }
        }
        return null;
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