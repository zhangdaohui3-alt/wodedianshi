package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;
import android.content.Context;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** Resolves URL-valued CatVod jx endpoints that return a media URL as text or JSON. */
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
        return resolve(play,requestHeaders,timeoutSeconds,configuredParsers,null,null,"");
    }

    /** Resolves HTTP JSON, hidden-WebView and JAR parsers using the current source context. */
    public static Resolved resolve(VodSpiderProtocol.PlayResult play,
                                   Map<String, String> requestHeaders,
                                   int timeoutSeconds,
                                   java.util.List<VodSpiderSiteConfig.ParserEndpoint> configuredParsers,
                                   VodSpiderRuntime runtime) throws Exception {
        return resolve(play,requestHeaders,timeoutSeconds,configuredParsers,runtime,null,"");
    }

    public static Resolved resolve(VodSpiderProtocol.PlayResult play,
                                   Map<String, String> requestHeaders,
                                   int timeoutSeconds,
                                   java.util.List<VodSpiderSiteConfig.ParserEndpoint> configuredParsers,
                                   VodSpiderRuntime runtime, Context context, String rulesJson) throws Exception {
        return resolve(play,requestHeaders,timeoutSeconds,configuredParsers,runtime,context,rulesJson,"");
    }

    /** Applies FongMi Site.click to the selected parser; fallback parsers retain their own click. */
    public static Resolved resolve(VodSpiderProtocol.PlayResult play,
                                   Map<String, String> requestHeaders,
                                   int timeoutSeconds,
                                   java.util.List<VodSpiderSiteConfig.ParserEndpoint> configuredParsers,
                                   VodSpiderRuntime runtime, Context context, String rulesJson,
                                   String siteClick) throws Exception {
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
        boolean aggregateAttempted = false;
        for (int candidateIndex=0;candidateIndex<candidates.size();candidateIndex++) {
            VodSpiderSiteConfig.ParserEndpoint candidate=candidates.get(candidateIndex);
            if (candidate == null) continue;
            String parserClick=resolveParserClick(play,candidate,siteClick,candidateIndex);
            // Type-4 already races every flag-compatible type-0/1 parser.
            // Do not repeat those same requests sequentially after the race fails.
            if (aggregateAttempted && (candidate.type == 0 || candidate.type == 1)) continue;
            try {
                if(candidate.type==0){
                    if(context==null)throw new IOException("type=0网页解析需要Android WebView上下文");
                    Resolved sniffed=VodWebViewSniffer.resolve(context,candidate.url,pageUrl,
                            VodRequestHeaders.merge(requestHeaders,candidate.headers),rulesJson,
                            parserClick,timeoutSeconds);
                    return new Resolved(sniffed.url,VodRequestHeaders.merge(requestHeaders,sniffed.headers));
                }
                if(candidate.type==2||candidate.type==3){
                    if(runtime==null)throw new IOException("当前Spider运行时未提供JAR扩展解析能力");
                    String payload=runtime.parseExtended(candidate.type,candidate.url,candidate.name,
                            play.flag,pageUrl,configuredParsers);
                    VodSpiderProtocol.PlayResult extensionResult=
                            VodSpiderProtocol.parsePlayerContent(payload);
                    if(extensionResult.kind==VodSpiderProtocol.PlayKind.NEEDS_PARSER){
                        if(context==null||extensionResult.qualities.isEmpty())
                            throw new IOException(candidate.name+" 返回网页待嗅探结果，但缺少WebView上下文或网页地址");
                        String extensionPage=extensionResult.qualities.get(Math.max(0,
                                Math.min(extensionResult.selectedQuality,extensionResult.qualities.size()-1))).url;
                        Resolved sniffed=VodWebViewSniffer.resolveDirectPage(context,extensionPage,
                                VodRequestHeaders.merge(VodRequestHeaders.merge(requestHeaders,candidate.headers),
                                        extensionResult.headers),
                                rulesJson,parserClick,timeoutSeconds);
                        return new Resolved(sniffed.url,mergeParserResultHeaders(
                                requestHeaders,candidate.headers,sniffed.headers));
                    }
                    Resolved extended=extensionResult.kind==VodSpiderProtocol.PlayKind.DIRECT
                            ?new Resolved(extensionResult.url,extensionResult.headers)
                            :parseResponse(payload);
                    if(extended==null)throw new IOException(candidate.name+" 未返回有效媒体地址");
                    return new Resolved(extended.url,mergeParserResultHeaders(
                            requestHeaders,candidate.headers,extended.headers));
                }
                if(candidate.type==4){
                    aggregateAttempted = true;
                    return resolveAggregate(play.flag,pageUrl,requestHeaders,timeoutSeconds,
                            configuredParsers,context,rulesJson,siteClick);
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
                // Preserve parser-level UA/Referer/Cookie on the final media request, just as type-4 does.
                return new Resolved(resolved.url,mergeParserResultHeaders(
                        requestHeaders,candidate.headers,resolved.headers));
            } catch (Exception failure) {
                lastFailure = failure instanceof IOException
                        ? (IOException)failure : new IOException(candidate.name+" 解析失败",failure);
            }
        }
        if (lastFailure != null) throw new IOException("TVBox解析器列表均未返回可播放地址："+lastFailure.getMessage(),lastFailure);
        throw new IOException("TVBox解析器列表没有有效的HTTP(S)解析地址");
    }

    static String resolveParserClick(VodSpiderProtocol.PlayResult play,
                                      VodSpiderSiteConfig.ParserEndpoint candidate,
                                      String siteClick,int candidateIndex) {
        if(candidateIndex!=0)return candidate==null?"":candidate.click;
        String preferred=siteClick==null?"":siteClick.trim();
        if(!preferred.isEmpty())return preferred;
        if(play!=null&&!play.rawPayload.isEmpty())try{
            String resultClick=new JSONObject(play.rawPayload).optString("click","").trim();
            if(!resultClick.isEmpty())return resultClick;
        }catch(JSONException ignored){ }
        return "";
    }

    static java.util.ArrayList<VodSpiderSiteConfig.ParserEndpoint> selectCandidates(
            VodSpiderProtocol.PlayResult play,
            java.util.List<VodSpiderSiteConfig.ParserEndpoint> configuredParsers) {
        java.util.ArrayList<VodSpiderSiteConfig.ParserEndpoint> candidates=new java.util.ArrayList<>();
        String explicit=play==null||play.parser==null?"":play.parser.trim();
        String namedParser="";
        String explicitEndpoint=explicit;
        if(explicit.startsWith("json:")) explicitEndpoint=explicit.substring(5).trim();
        else if(explicit.startsWith("parse:")){
            namedParser=explicit.substring(6).trim();
            explicitEndpoint="";
        }
        if(isHttpUrlTemplate(explicitEndpoint)){
            // Keep the Spider-supplied endpoint first, but reuse the matching
            // configured CatVod Parse descriptor when present. FongMi carries
            // that descriptor's headers/click/ext/flags into ParseJob; dropping
            // them here makes otherwise identical explicit jx URLs behave differently.
            int explicitType=explicit.startsWith("json:")?1:-1;
            VodSpiderSiteConfig.ParserEndpoint configured=findConfiguredEndpoint(
                    configuredParsers,explicitEndpoint,explicitType,play.flag);
            // FongMi's bare HTTP playUrl is a WebView parser (type 0).
            // CatVod's explicit json: directive is a JSON endpoint (type 1).
            // A bare jx endpoint defaults to JSON only when no imported descriptor
            // identifies its actual type; otherwise preserve the configured type.
            int fallbackType=explicitType>=0?explicitType:
                    configuredEndpointType(configuredParsers,explicitEndpoint);
            candidates.add(configured==null
                    ?new VodSpiderSiteConfig.ParserEndpoint(
                            fallbackType==1?"Spider JSON":"Spider Web",explicitEndpoint,fallbackType)
                    :configured);
        }
        boolean allowConfiguredFallback=explicit.isEmpty()||"1".equals(explicit)
                ||"true".equalsIgnoreCase(explicit)||isHttpUrlTemplate(explicitEndpoint)
                ||!namedParser.isEmpty();
        if(configuredParsers!=null){
            // A named parser may be an HTTP JSON endpoint or a JAR extension.
            if(!namedParser.isEmpty())for(VodSpiderSiteConfig.ParserEndpoint parser:configuredParsers){
                if(!isSupportedCandidate(parser,play.flag))continue;
                if(parser.name.equalsIgnoreCase(namedParser)) candidates.add(parser);
            }
            if(allowConfiguredFallback){
                // Unknown names may fall back to safe URL-based parsers and TVBox
                // type-2 Json JAR adapters. Do not execute unrelated type-0 WebViews,
                // type-3 Mix JARs or type-4 aggregate entries for an unresolved name.
                // A matching named extension itself was already added above.
                for(int pass=0;pass<4;pass++)for(VodSpiderSiteConfig.ParserEndpoint parser:configuredParsers){
                    if(!isSupportedCandidate(parser,play.flag))continue;
                    if(!namedParser.isEmpty()&&parser.type!=1&&parser.type!=2)continue;
                    boolean extension=parser.type==2||parser.type==3;
                    if(pass==0&&!extension||pass==1&&parser.type!=4
                            ||pass==2&&parser.type!=0||pass==3&&parser.type!=1)continue;
                    boolean alreadyAdded=false;
                    for(VodSpiderSiteConfig.ParserEndpoint existing:candidates)
                        if(existing.type==parser.type&&existing.url.equals(parser.url)) {
                            alreadyAdded=true; break;
                        }
                    if(!alreadyAdded)candidates.add(parser);
                }
            }
        }
        return candidates;
    }
    private static int configuredEndpointType(
            java.util.List<VodSpiderSiteConfig.ParserEndpoint> configuredParsers,String url) {
        if(configuredParsers==null)return 0;
        // Preserve only the parser kind when this URL is configured for another
        // flag. Never leak that parser's headers, ext or click into this playback.
        for(VodSpiderSiteConfig.ParserEndpoint parser:configuredParsers)
            if(parser!=null&&parser.url.equals(url)&&(parser.type==0||parser.type==1))
                return parser.type;
        return 0;
    }

    private static VodSpiderSiteConfig.ParserEndpoint findConfiguredEndpoint(
            java.util.List<VodSpiderSiteConfig.ParserEndpoint> configuredParsers,
            String url,int type,String flag) {
        if(configuredParsers==null)return null;
        // Plain Spider jx URLs do not declare a parser type, so inherit the
        // exact configured descriptor. An explicit json: directive remains type 1.
        for(VodSpiderSiteConfig.ParserEndpoint parser:configuredParsers)
            if(parser!=null&&(type<0||parser.type==type)&&parser.url.equals(url)
                    &&(parser.flags.isEmpty()||parser.flags.contains(flag)))
                return parser;
        return null;
    }

    /** TVBox type-4 super parse: race matching type-0 WebView and type-1 JSON parsers. */
    private static Resolved resolveAggregate(String flag,String pageUrl,
            Map<String,String> requestHeaders,int timeoutSeconds,
            java.util.List<VodSpiderSiteConfig.ParserEndpoint> configuredParsers,
            Context context,String rulesJson,String siteClick) throws Exception {
        java.util.ArrayList<VodSpiderSiteConfig.ParserEndpoint> endpoints=new java.util.ArrayList<>();
        if(configuredParsers!=null)for(VodSpiderSiteConfig.ParserEndpoint parser:configuredParsers)
            if(parser!=null&&(parser.type==0||parser.type==1)&&isHttpUrlTemplate(parser.url)
                    &&(parser.flags.isEmpty()||parser.flags.contains(flag)))endpoints.add(parser);
        if(endpoints.isEmpty())throw new IOException("聚合解析没有匹配的type=0/1解析器");
        int timeoutMs=Math.min(15000,Math.max(500,timeoutSeconds*1000));
        ExecutorService executor=Executors.newFixedThreadPool(Math.min(4,endpoints.size()));
        CompletionService<Resolved> completion=new ExecutorCompletionService<>(executor);
        java.util.ArrayList<Future<Resolved>> futures=new java.util.ArrayList<>();
        try{
            for(VodSpiderSiteConfig.ParserEndpoint endpoint:endpoints)
                futures.add(completion.submit(()->{
                    if(endpoint.type==0){
                        if(context==null)throw new IOException("type=4网页候选缺少WebView上下文");
                        String click=siteClick==null||siteClick.trim().isEmpty()
                                ?endpoint.click:siteClick.trim();
                        return VodWebViewSniffer.resolve(context,endpoint.url,pageUrl,
                                VodRequestHeaders.merge(requestHeaders,endpoint.headers),rulesJson,click,
                                Math.max(1,timeoutMs/1000));
                    }
                    return resolveJsonEndpoint(endpoint,pageUrl,requestHeaders,timeoutMs);
                }));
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
        // Parser-specific headers are part of the playback contract too; do not
        // lose them after using them to fetch the parser response.
        return new Resolved(parsed.url,mergeParserResultHeaders(requestHeaders,endpoint.headers,parsed.headers));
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
            // CatVod JAR parsers receive the complete ext object, not just flag/header.
            // Keep custom keys (for example parse parameters and site-specific options)
            // intact while normalizing the fields that this app also exposes separately.
            if(parser!=null&&!parser.ext.isEmpty()){
                Object original=new JSONTokener(parser.ext).nextValue();
                if(original instanceof JSONObject)ext=(JSONObject)original;
            }
            if(parser!=null&&!parser.flags.isEmpty())ext.put("flag",new JSONArray(parser.flags));
            if(parser!=null&&!parser.headers.isEmpty())ext.put("header",new JSONObject(parser.headers));
        }catch(JSONException ignored){ }
        return ext.toString();
    }

    static String parserExtUrl(VodSpiderSiteConfig.ParserEndpoint parser){
        String url=parser==null?"":parser.url;
        String ext=parserExtJson(parser);
        if(ext.equals("{}"))return url;
        int fragment=url.indexOf('#');
        String suffix=fragment<0?"":url.substring(fragment);
        String endpoint=fragment<0?url:url.substring(0,fragment);
        String separator=endpoint.indexOf('?')<0?"?":
                (endpoint.endsWith("?")||endpoint.endsWith("&")?"":"&");
        String encoded=encodeUrlSafeNoPadding(ext.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return endpoint+separator+"cat_ext="+encoded+suffix;
    }

    /** Pure-Java URL-safe Base64 encoder: works on API 23 and in local JVM tests. */
    private static String encodeUrlSafeNoPadding(byte[] input) {
        final char[] alphabet="ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".toCharArray();
        StringBuilder output=new StringBuilder((input.length*4+2)/3);
        int index=0;
        while(index+3<=input.length){
            int value=((input[index]&0xff)<<16)|((input[index+1]&0xff)<<8)|(input[index+2]&0xff);
            output.append(alphabet[(value>>>18)&63]).append(alphabet[(value>>>12)&63])
                    .append(alphabet[(value>>>6)&63]).append(alphabet[value&63]);
            index+=3;
        }
        int remaining=input.length-index;
        if(remaining==1){
            int value=(input[index]&0xff)<<16;
            output.append(alphabet[(value>>>18)&63]).append(alphabet[(value>>>12)&63]);
        }else if(remaining==2){
            int value=((input[index]&0xff)<<16)|((input[index+1]&0xff)<<8);
            output.append(alphabet[(value>>>18)&63]).append(alphabet[(value>>>12)&63])
                    .append(alphabet[(value>>>6)&63]);
        }
        return output.toString();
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

    static Map<String,String> mergeParserResultHeaders(Map<String,String> requestHeaders,
            Map<String,String> parserHeaders,Map<String,String> responseHeaders) {
        return VodRequestHeaders.merge(VodRequestHeaders.merge(requestHeaders,parserHeaders),responseHeaders);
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
                putResolvedHeader(result,name,value);
            }
        }
        // FongMi ParseJob.getHeader also accepts response-level aliases, not
        // only a nested header/headers object. "ua" is normalized to User-Agent.
        JSONArray responseNames=object.names();
        if(responseNames!=null)for(int i=0;i<responseNames.length();i++){
            String actual=responseNames.optString(i,"");
            String normalized=actual.toLowerCase(java.util.Locale.ROOT);
            if("user-agent".equals(normalized)||"ua".equals(normalized)
                    ||"referer".equals(normalized)||"cookie".equals(normalized))
                if(!object.isNull(actual))
                    putResolvedHeader(result,actual,object.optString(actual,""));
        }
        return result;
    }

    private static void putResolvedHeader(Map<String,String> headers,String rawName,String value){
        String name=rawName==null?"":rawName.trim();
        if("ua".equalsIgnoreCase(name))name="User-Agent";
        if(!name.matches("[-A-Za-z0-9!#$%&'*+.^_|~]{1,128}")
                ||value==null||value.length()>4096||hasControl(name)||hasControl(value))return;
        String previous=null;
        for(String existing:headers.keySet())
            if(existing.equalsIgnoreCase(name)){previous=existing;break;}
        if(previous!=null)headers.remove(previous);
        if(headers.size()<32||previous!=null)headers.put(name,value);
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