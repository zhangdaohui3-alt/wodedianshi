package com.wodedianshi.tv;

import android.util.Log;
import android.webkit.CookieManager;
import android.net.Uri;
import java.io.InputStream;
import com.fongmi.quickjs.QuickJS;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.function.BooleanSupplier;

public final class VodSpiderQuickJsRuntime implements AutoCloseable {
    private static final int MAX_PROXY_BODY_BYTES = 8 * 1024 * 1024;
    private static final int MAX_PROXY_JSON_CHARS = 12 * 1024 * 1024;
    private static final ExecutorService HTTP = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "MyTV-Spider-HTTP"); t.setDaemon(true); return t;
    });
    private final VodSpiderSiteConfig site;
    private final QuickJS engine;
    private final VodSpiderQuickJsModuleLoader modules;
    private final VodSpiderQuickJsNetBridge netBridge;
    private final Map<String,String> local = new LinkedHashMap<>();
    // Each CatVod proxyUrl(params) gets its own immutable parameter-bound endpoint.
    private final Map<String,String> localProxyUrls = new ConcurrentHashMap<>();
    // Stream responses opened by QuickJS are transferred once into the local player proxy.
    private final Map<String,VodSpiderHttpClient.StreamResponse> proxyStreams = new ConcurrentHashMap<>();
    // Java owns callbacks; QuickJS only retains stop functions keyed by opaque tokens.
    private final Map<String,Consumer<org.json.JSONObject>> danmakuCallbacks = new ConcurrentHashMap<>();
    private volatile boolean closed;

    private VodSpiderQuickJsRuntime(VodSpiderSiteConfig site) throws Exception {
        if (site == null || site.api == null ||
                !(site.api.startsWith("http://") || site.api.startsWith("https://")))
            throw new IllegalArgumentException("QuickJS Spider api must be an HTTP(S) module URL");
        this.site = site;
        modules = new VodSpiderQuickJsModuleLoader(site.api, site.headers, site.timeoutSeconds);
        engine = new QuickJS(32);
        netBridge = new VodSpiderQuickJsNetBridge(site.key, site.api, site.headers);
        boolean ok = false;
        try {
            engine.setModuleLoader(modules).join();
            installHost();
            start();
            ok = true;
        } finally {
            if (!ok) { netBridge.close(); modules.clear(); engine.close(); }
        }
    }

    public static VodSpiderQuickJsRuntime open(VodSpiderSiteConfig site) throws Exception {
        return new VodSpiderQuickJsRuntime(site);
    }

    private void installHost() {
        engine.bindAsync("mytvNetReq", args -> CompletableFuture.supplyAsync(() -> request(args), HTTP)).join();
        engine.bindAsync("mytvNetStreamOpen", args -> CompletableFuture.supplyAsync(() -> openStream(args), HTTP)).join();
        engine.bindAsync("mytvNetStreamRead", args -> CompletableFuture.supplyAsync(() -> readStream(args), HTTP)).join();
        engine.bind("mytvNetStreamClose", args -> closeStream(arg(args,0))).join();
        engine.bind("mytvCookieGet", args -> getWebCookie(arg(args,0))).join();
        engine.bind("mytvCookieSet", args -> setWebCookie(arg(args,0), arg(args,1))).join();
        engine.bind("mytvLocalGet", args -> { synchronized(local) { return local.get(arg(args,0)); } }).join();
        engine.bind("mytvLocalSet", args -> {
            String k=arg(args,0), v=arg(args,1);
            if(k.length()>512 || v.length()>65536) throw new IllegalArgumentException("local storage limit exceeded");
            synchronized(local) { local.put(k,v); } return true;
        }).join();
        engine.bind("mytvLocalDelete", args -> {
            synchronized(local) { local.remove(arg(args,0)); } return true;
        }).join();
        engine.bind("mytvHtmlQuery", args -> {
            String html=arg(args,0);
            Object raw=args.length>1?args[1]:null;
            String plan=raw instanceof QuickJS.Json?((QuickJS.Json)raw).text():String.valueOf(raw);
            return VodSpiderHtmlQuery.query(html,plan);
        }).join();
        engine.bind("mytvMd5", args -> VodSpiderCrypto.md5(arg(args,0))).join();
        engine.bind("mytvSha256", args -> VodSpiderCrypto.sha256(arg(args,0))).join();
        engine.bind("mytvRandom", args -> VodSpiderCrypto.randomUrlSafe(args.length>0 && args[0] instanceof Number ? ((Number)args[0]).intValue() : 0)).join();
        engine.bind("mytvAes", args -> VodSpiderCrypto.aes(arg(args,0), boolArg(args,1), arg(args,2), boolArg(args,3), arg(args,4), arg(args,5), boolArg(args,6))).join();
        engine.bind("mytvDes", args -> VodSpiderCrypto.des(arg(args,0), boolArg(args,1), arg(args,2), boolArg(args,3), arg(args,4), arg(args,5), boolArg(args,6))).join();
        engine.bind("mytvRsa", args -> VodSpiderCrypto.rsa(arg(args,0), boolArg(args,1), boolArg(args,2), arg(args,3), boolArg(args,4), arg(args,5), boolArg(args,6))).join();
        engine.bind("mytvJoinUrl", args -> java.net.URI.create(arg(args,0)).resolve(arg(args,1)).toString()).join();
        engine.bind("mytvProxyUrl", args -> proxyUrl(args)).join();
        engine.bind("mytvProxyStreamTake", args -> takeProxyStream(arg(args,0))).join();
        engine.bind("mytvSpiderLog", args -> { Log.d("MyTVSpider","Spider log event"); return null; }).join();
        engine.bind("mytvDanmakuUrl", args -> danmakuUrl(arg(args, 0))).join();
        engine.bind("mytvDanmakuEmit", args -> {
            String token = arg(args, 0);
            Consumer<org.json.JSONObject> callback = danmakuCallbacks.get(token);
            if (callback == null || args == null || args.length < 2) return false;
            try {
                callback.accept(parseDanmakuItem(arg(args, 1)));
                return true;
            } catch (Exception failure) {
                Log.w("MyTVSpider", "Ignoring invalid QuickJS danmaku event", failure);
                return false;
            }
        }).join();
        String host = "globalThis.__mytvCatVodDanmakuStops=new Map();globalThis.__mytvCatVodStreams=new Map();globalThis.__mytvCatVodGeneratorReaders=new Map();globalThis.__mytvCatVodStreamSeq=0;globalThis.__mytvCatVodActiveGenerator=null;globalThis.__mytvCatVodNextQueue=Promise.resolve();globalThis.__mytvCatVodHost={" +
            "siteKey:"+js(site.key)+","+
            "net:{getCookie:url=>mytvCookieGet(url),setCookie:(url,cookie)=>mytvCookieSet(url,cookie),req:async(url,opt={})=>{const r=await mytvNetReq(url,opt);const mode=Number(opt.buffer)||0;if(mode>=1&&mode<=3){const encoded=r.contentBase64||'';const alphabet='ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';const out=[];let value=0,bits=0;for(const ch of encoded){if(ch==='=')break;const n=alphabet.indexOf(ch);if(n<0)continue;value=(value<<6)|n;bits+=6;if(bits>=8){bits-=8;out.push((value>>bits)&255)}}const bytes=new Uint8Array(out);r.content=mode===1?bytes:(mode===2?encoded:bytes.buffer);delete r.contentBase64;}return r},json:async(url,opt={})=>{const r=await globalThis.__mytvCatVodHost.net.req(url,opt);const code=Number(r.code)||0;if(code<200||code>=300)throw new Error('HTTP '+code+' '+String(r.content||'').slice(0,512));try{return JSON.parse(r.content)}catch(e){throw new Error('Invalid JSON response: '+e.message)}},batch:async(requests,limit=4)=>{if(!Array.isArray(requests))throw new TypeError('net.batch expects an array');const count=Math.max(1,Math.min(16,Math.floor(Number(limit)||4)));const results=new Array(requests.length);let cursor=0;const workers=Array.from({length:Math.min(count,requests.length)},async()=>{while(true){const index=cursor++;if(index>=requests.length)return;const item=requests[index]||{};try{results[index]=await globalThis.__mytvCatVodHost.net.req(item.url,item.options||{})}catch(e){results[index]={error:String(e&&e.message||e),code:0,content:'',headers:{}}}}});await Promise.all(workers);return results},map:async(items,mapper,limit=4)=>{if(!Array.isArray(items)||typeof mapper!=='function')throw new TypeError('net.map expects an array and mapper');const count=Math.max(1,Math.min(16,Math.floor(Number(limit)||4)));const results=new Array(items.length);let cursor=0,failed=false,failure=null;const workers=Array.from({length:Math.min(count,items.length)},async()=>{while(!failed){const index=cursor++;if(index>=items.length)return;try{results[index]=await mapper(items[index],index)}catch(e){if(!failed){failed=true;failure=e}return}}});await Promise.all(workers);if(failed)throw failure;return results},stream:async(source,opt={})=>{if(typeof source==='string'){const r=await mytvNetStreamOpen(source,opt);return {code:r.code,url:r.url,contentType:r.contentType,headers:r.headers,stream:r.body}}const iterator=source&&typeof source[Symbol.asyncIterator]==='function'?source[Symbol.asyncIterator]():source&&typeof source[Symbol.iterator]==='function'?source[Symbol.iterator]():null;if(!iterator)throw new TypeError('net.stream expects a URL, iterable or async iterable');const id=String(++globalThis.__mytvCatVodStreamSeq);globalThis.__mytvCatVodStreams.set(id,iterator);globalThis.__mytvCatVodGeneratorReaders.set(id,new Set());return {contentType:'application/octet-stream',stream:{__mytvGeneratorToken:id}}},openStream:async(url,opt={})=>{const owner=globalThis.__mytvCatVodActiveGenerator;const r=await mytvNetStreamOpen(url,opt);const token=r.body.__mytvStreamToken;if(owner){const readers=globalThis.__mytvCatVodGeneratorReaders.get(owner);if(readers)readers.add(token);}const decode64=s=>{const a='ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';let out=[],v=0,b=0;for(const ch of s){if(ch==='=')break;const n=a.indexOf(ch);if(n<0)continue;v=(v<<6)|n;b+=6;if(b>=8){b-=8;out.push((v>>b)&255)}}return new Uint8Array(out).buffer};return {code:r.code,url:r.url,contentType:r.contentType,headers:r.headers,read:async(size=65536)=>{const chunk=await mytvNetStreamRead(token,size);return chunk==null?null:decode64(chunk)},close:()=>{if(owner){const readers=globalThis.__mytvCatVodGeneratorReaders.get(owner);if(readers)readers.delete(token);}return mytvNetStreamClose(token)},toJSON:()=>({__mytvStreamToken:token})}}},"+
            "local:{get:k=>{const v=mytvLocalGet(k);return v==null?null:JSON.parse(v)},set:(k,v)=>mytvLocalSet(k,JSON.stringify(v)),delete:k=>mytvLocalDelete(k)},"+
            "md5X:s=>mytvMd5(String(s??'')),sha256X:s=>mytvSha256(String(s??'')),randomX:n=>mytvRandom(Number(n)||0)," +
            "aesX:(...a)=>mytvAes(...a),desX:(...a)=>mytvDes(...a),rsaX:(...a)=>mytvRsa(...a),joinUrl:(a,b)=>mytvJoinUrl(a,b)," +
            "js:{},dialog:async()=>null,wasm:{},"+
            "proxyUrl:(params={},localOnly=true)=>mytvProxyUrl(params,localOnly),danmakuUrl:id=>mytvDanmakuUrl(id),openWeb:(url,opt={})=>mytvNetReq(url,opt),"+
            "htmlQuery:(html,plan)=>JSON.parse(mytvHtmlQuery(html,plan)),"+
            "log:m=>mytvSpiderLog(String(m))};";
        engine.evaluate(host,"<mytv-host>").join();
        netBridge.install(engine);
    }

    private void start() throws Exception {
        String code = "import * as entry from "+js(site.api)+"; import SpiderBase from 'catvod';"+
            "const C=entry.default||entry.Spider;"+
            "if(typeof C!=='function')throw new Error('Spider module must export default class or named Spider');"+
            "const s=new C();globalThis.__mytvSpider=s;"+
            "globalThis.__mytvBridge={call:async(m,a)=>{const f=s[m];"+
            "if(typeof f!=='function')throw new Error('Spider entrypoint unavailable: '+m);"+
            "let v=await f.apply(s,a||[]);"+
            "if(m==='proxy'&&Array.isArray(v)&&v.length>=3){const body=v[2];const bytes=body instanceof ArrayBuffer?new Uint8Array(body):ArrayBuffer.isView(body)?new Uint8Array(body.buffer,body.byteOffset,body.byteLength):null;"+
            "if(bytes){if(bytes.byteLength>8388608)throw new RangeError('QuickJS proxy binary body exceeds 8 MiB');const alphabet='ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';let encoded='';"+
            "for(let i=0;i<bytes.length;i+=3){const a=bytes[i],hasB=i+1<bytes.length,hasC=i+2<bytes.length,b=hasB?bytes[i+1]:0,c=hasC?bytes[i+2]:0,n=(a<<16)|(b<<8)|c;encoded+=alphabet[(n>>18)&63]+alphabet[(n>>12)&63]+(hasB?alphabet[(n>>6)&63]:'=')+(hasC?alphabet[n&63]:'=')}v=v.slice();v[2]={__mytvProxyBinaryBase64:encoded};}}"+
            "return typeof v==='string'?v:JSON.stringify(v==null?{}:v)},"+
            "danmakuStart:async(id,token)=>{if(typeof s.danmaku!=='function')return false;const stop=await s.danmaku(id,item=>{if(item!=null)mytvDanmakuEmit(String(token),JSON.stringify(item))});if(typeof stop!=='function')throw new TypeError('CatVod danmaku(id, emit) must return a stop function');globalThis.__mytvCatVodDanmakuStops.set(String(token),stop);return true},"+
            "danmakuStop:async(token)=>{const key=String(token);const stops=globalThis.__mytvCatVodDanmakuStops;const stop=stops.get(key);stops.delete(key);if(typeof stop==='function')await stop();return !!stop},"+
            "danmakuStopAll:async()=>{const stops=globalThis.__mytvCatVodDanmakuStops;const pending=Array.from(stops.values());stops.clear();await Promise.all(pending.map(stop=>Promise.resolve().then(stop).catch(()=>{})));return true},"+
            "streamNext:async(id)=>{const streams=globalThis.__mytvCatVodStreams;const key=String(id);const run=async()=>{const it=streams.get(key);if(!it)return JSON.stringify({done:true});const previous=globalThis.__mytvCatVodActiveGenerator;globalThis.__mytvCatVodActiveGenerator=key;try{const step=await it.next();if(step.done){streams.delete(key);globalThis.__mytvCatVodGeneratorReaders.delete(key);return JSON.stringify({done:true})};const value=step.value;const bytes=value instanceof ArrayBuffer?new Uint8Array(value):ArrayBuffer.isView(value)?new Uint8Array(value.buffer,value.byteOffset,value.byteLength):null;if(!bytes)throw new TypeError('Spider stream chunks must be ArrayBuffer or TypedArray');if(bytes.byteLength>1048576)throw new RangeError('Spider stream chunk exceeds 1 MiB');const chars='ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';let encoded='';for(let i=0;i<bytes.length;i+=3){const a=bytes[i],hasB=i+1<bytes.length,hasC=i+2<bytes.length,b=hasB?bytes[i+1]:0,c=hasC?bytes[i+2]:0,n=(a<<16)|(b<<8)|c;encoded+=chars[(n>>18)&63]+chars[(n>>12)&63]+(hasB?chars[(n>>6)&63]:'=')+(hasC?chars[n&63]:'=')}return JSON.stringify({done:false,base64:encoded})}finally{globalThis.__mytvCatVodActiveGenerator=previous}};const pending=globalThis.__mytvCatVodNextQueue.then(run,run);globalThis.__mytvCatVodNextQueue=pending.then(()=>{},()=>{});return pending},"+
            "streamClose:async(id)=>{const streams=globalThis.__mytvCatVodStreams;const readers=globalThis.__mytvCatVodGeneratorReaders;const key=String(id);const it=streams.get(key);streams.delete(key);const active=readers.get(key);readers.delete(key);if(active){for(const token of active){try{mytvNetSessionStreamClose(token)}catch(ignore){}try{mytvNetStreamClose(token)}catch(ignore){}}active.clear();}if(it&&typeof it.return==='function')await it.return();return true},"+
            "streamCloseAll:async()=>{const streams=globalThis.__mytvCatVodStreams;const readers=globalThis.__mytvCatVodGeneratorReaders;for(const active of readers.values()){for(const token of active){try{mytvNetSessionStreamClose(token)}catch(ignore){}try{mytvNetStreamClose(token)}catch(ignore){}}active.clear();}readers.clear();const pending=Array.from(streams.values());streams.clear();await Promise.all(pending.map(it=>typeof it.return==='function'?Promise.resolve(it.return()).catch(()=>{}):Promise.resolve()));return true}};"+
            "if(typeof s.init==='function')await s.init("+js(site.ext==null?"":site.ext)+");";
        engine.evaluateModule(code,site.api+"#mytv-bootstrap").get(timeout(),TimeUnit.MILLISECONDS);
    }

    public String homeContent(boolean filter)throws Exception{return call("homeContent",filter);}
    public String homeVideoContent()throws Exception{return call("homeVideoContent");}
    public String categoryContent(String tid,String page,boolean filter,Map<String,String> ext)throws Exception{
        return call("categoryContent",tid,page,filter,ext==null?Collections.emptyMap():ext);
    }
    public String detailContent(List<String> ids)throws Exception{return call("detailContent",ids==null?Collections.emptyList():ids);}
    public String searchContent(String key,boolean quick,String page)throws Exception{
        if(!site.searchable)throw new IllegalStateException("该 Spider 来源未启用搜索");
        return call("searchContent",key,quick&&site.quickSearch,page);
    }
    public String playerContent(String flag,String id,List<String> vip)throws Exception{
        return call("playerContent",flag,id,vip==null?Collections.emptyList():vip);
    }
    public String liveContent(String url)throws Exception{return call("liveContent",url);}
    public boolean manualVideoCheck() throws Exception { return Boolean.parseBoolean(call("manualVideoCheck")); }
    public boolean isVideoFormat(String url) throws Exception { return Boolean.parseBoolean(call("isVideoFormat",url)); }
    public String action(String action)throws Exception{return call("action",action);}

    private String danmakuUrl(String id) {
        if (id == null || id.trim().isEmpty())
            throw new IllegalArgumentException("Danmaku ID is required");
        return new Uri.Builder().scheme("spider").authority(site.key).appendPath(id).build().toString();
    }

    /** Starts CatVod QuickJS danmaku and owns its returned stop function. */
    public synchronized AutoCloseable danmaku(String id, Consumer<org.json.JSONObject> emit) throws Exception {
        ensureOpen();
        if (id == null || id.trim().isEmpty() || emit == null)
            throw new IllegalArgumentException("Danmaku ID and emit callback are required");
        String token = java.util.UUID.randomUUID().toString();
        danmakuCallbacks.put(token, emit);
        try {
            Object started = engine.invokeTimed(timeout(), "__mytvBridge", "danmakuStart",
                    f -> {}, () -> {}, id, token).get(timeout() + 1000, TimeUnit.MILLISECONDS);
            if (!Boolean.TRUE.equals(started)) {
                danmakuCallbacks.remove(token);
                return null;
            }
        } catch (Exception failure) {
            danmakuCallbacks.remove(token);
            try { engine.invokeTimed(1000, "__mytvBridge", "danmakuStop", f -> {}, () -> {}, token)
                    .get(1500, TimeUnit.MILLISECONDS); } catch (Exception ignored) { }
            throw failure;
        }
        final java.util.concurrent.atomic.AtomicBoolean stopped = new java.util.concurrent.atomic.AtomicBoolean();
        return () -> {
            if (!stopped.compareAndSet(false, true)) return;
            stopDanmaku(token);
        };
    }

    private synchronized void stopDanmaku(String token) throws Exception {
        danmakuCallbacks.remove(token);
        if (closed) return;
        engine.invokeTimed(Math.min(5000L, timeout()), "__mytvBridge", "danmakuStop",
                f -> {}, () -> {}, token).get(Math.min(6000L, timeout() + 1000L), TimeUnit.MILLISECONDS);
    }

    static org.json.JSONObject parseDanmakuItem(String payload) throws org.json.JSONException {
        if (payload == null || payload.trim().isEmpty())
            throw new org.json.JSONException("Danmaku event must be a JSON object");
        return new org.json.JSONObject(payload);
    }

    private String call(String method,Object... args)throws Exception{
        ensureOpen();
        Object value=engine.invokeTimed(timeout(),"__mytvBridge","call",f->{},()->{},method,(Object)args)
            .get(timeout()+1000,TimeUnit.MILLISECONDS);
        return value==null?"{}":String.valueOf(value);
    }

    private String proxyUrl(Object[] args) {
        ensureOpen();
        try {
            Map<?,?> raw = objectMap(args != null && args.length > 0 ? args[0] : null);
            Map<String,String> base = new LinkedHashMap<>();
            for (Map.Entry<?,?> entry : raw.entrySet()) {
                if (!(entry.getKey() instanceof String) || !(entry.getValue() instanceof String))
                    throw new IllegalArgumentException("CatVod proxy parameters must be string pairs");
                String key = (String) entry.getKey();
                if (!"siteKey".equals(key)) base.put(key, (String) entry.getValue());
            }
            base.put("siteKey", site.key);
            // CatVod may call proxyUrl repeatedly with different do/id/header parameters.
            // Reusing the first URL silently routes later videos through stale parameters.
            String parameterKey = new org.json.JSONObject(new java.util.TreeMap<>(base)).toString();
            String endpoint;
            synchronized (this) {
                endpoint = localProxyUrls.get(parameterKey);
                if (endpoint == null) {
                    final Map<String,String> bound = new LinkedHashMap<>(base);
                    endpoint = VodSpiderJavaRuntime.registerProxyEndpoint(site.key, requestParams -> {
                        Map<String,String> merged = new LinkedHashMap<>(bound);
                        if (requestParams != null) merged.putAll(requestParams);
                        merged.put("siteKey", site.key);
                        if (bound.containsKey("do")) merged.put("do", bound.get("do"));
                        return proxyResponse(merged);
                    });
                    localProxyUrls.put(parameterKey, endpoint);
                }
            }
            boolean localOnly = args == null || args.length < 2 || !Boolean.FALSE.equals(args[1]);
            return localOnly ? endpoint : VodSpiderJavaRuntime.toLanProxyUrl(endpoint);
        } catch (Exception failure) {
            throw new IllegalStateException("Cannot register CatVod QuickJS proxy endpoint", failure);
        }
    }

    /** CatVod tuple adapter. This is bounded buffering, not a JS streaming bridge. */
    /** Public host bridge for CatVod proxy requests; remains owned by this QuickJS session. */
    public VodSpiderProxyResponse proxyResponse(Map<String,String> params) throws Exception {
        String encoded = call("proxy", params == null ? Collections.emptyMap() : params);
        if (encoded == null || encoded.length() > MAX_PROXY_JSON_CHARS)
            throw new IllegalArgumentException("QuickJS proxy JSON exceeds the 12 MiB transport limit");
        org.json.JSONArray tuple = new org.json.JSONArray(encoded);
        if (tuple.length() < 3 || tuple.length() > 4)
            throw new IllegalArgumentException("QuickJS proxy must return [status, mime, body, headers?]");
        int status = tuple.getInt(0);
        if (status < 100 || status > 599)
            throw new IllegalArgumentException("QuickJS proxy status is outside HTTP range");
        String mime = tuple.getString(1);
        if (mime == null || mime.trim().isEmpty())
            throw new IllegalArgumentException("QuickJS proxy MIME type is required");
        Object bodyValue = tuple.get(2);
        if (bodyValue instanceof org.json.JSONObject
                && ((org.json.JSONObject) bodyValue).has("__mytvGeneratorToken")) {
            String token = ((org.json.JSONObject) bodyValue).getString("__mytvGeneratorToken");
            Map<String,String> streamHeaders = new LinkedHashMap<>();
            if (tuple.length() > 3 && !tuple.isNull(3)) {
                Map<?,?> rawHeaders = objectMap(tuple.get(3));
                for (Map.Entry<?,?> entry : rawHeaders.entrySet()) {
                    if (!(entry.getKey() instanceof String) || !(entry.getValue() instanceof String))
                        throw new IllegalArgumentException("QuickJS proxy headers must be string pairs");
                    String name = ((String) entry.getKey()).trim();
                    String value = (String) entry.getValue();
                    if (name.isEmpty() || name.indexOf('\r') >= 0 || name.indexOf('\n') >= 0
                            || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0)
                        throw new IllegalArgumentException("QuickJS proxy header contains invalid characters");
                    streamHeaders.put(name, value);
                }
            }
            return VodSpiderProxyResponse.from(new Object[]{status, mime,
                    new QuickJsGeneratorInputStream(token), streamHeaders});
        }
        if (bodyValue instanceof org.json.JSONObject
                && ((org.json.JSONObject) bodyValue).has("__mytvStreamToken")) {
            String token = ((org.json.JSONObject) bodyValue).getString("__mytvStreamToken");
            Map<String,String> streamHeaders = new LinkedHashMap<>();
            if (tuple.length() > 3 && !tuple.isNull(3)) {
                Map<?,?> rawHeaders = objectMap(tuple.get(3));
                for (Map.Entry<?,?> entry : rawHeaders.entrySet()) {
                    if (!(entry.getKey() instanceof String) || !(entry.getValue() instanceof String))
                        throw new IllegalArgumentException("QuickJS proxy headers must be string pairs");
                    String name = ((String) entry.getKey()).trim();
                    String value = (String) entry.getValue();
                    if (name.isEmpty() || name.indexOf('\r') >= 0 || name.indexOf('\n') >= 0
                            || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0)
                        throw new IllegalArgumentException("QuickJS proxy header contains invalid characters");
                    streamHeaders.put(name, value);
                }
            }
            InputStream stream = takeProxyStream(token);
            return VodSpiderProxyResponse.from(new Object[]{status, mime, stream, streamHeaders});
        }
        byte[] body;
        if (bodyValue instanceof String) {
            String text = (String) bodyValue;
            if (text.length() > MAX_PROXY_BODY_BYTES)
                throw new IllegalArgumentException("QuickJS proxy body exceeds 8 MiB");
            body = text.getBytes(StandardCharsets.UTF_8);
        } else if (bodyValue instanceof org.json.JSONArray) {
            org.json.JSONArray bytes = (org.json.JSONArray) bodyValue;
            if (bytes.length() > MAX_PROXY_BODY_BYTES)
                throw new IllegalArgumentException("QuickJS proxy body exceeds 8 MiB");
            body = new byte[bytes.length()];
            for (int i = 0; i < bytes.length(); i++) {
                int value = bytes.getInt(i);
                if (value < 0 || value > 255)
                    throw new IllegalArgumentException("QuickJS proxy byte is outside 0..255");
                body[i] = (byte) value;
            }
        } else if (bodyValue instanceof org.json.JSONObject
                && ((org.json.JSONObject) bodyValue).has("__mytvProxyBinaryBase64")) {
            body = decodeProxyBase64Body(
                    ((org.json.JSONObject) bodyValue).getString("__mytvProxyBinaryBase64"));
        } else if (bodyValue instanceof org.json.JSONObject
                && ((org.json.JSONObject) bodyValue).has("base64")) {
            String base64 = ((org.json.JSONObject) bodyValue).getString("base64");
            body = decodeProxyBase64Body(base64);
        } else {
            throw new IllegalArgumentException("QuickJS proxy body must be text, byte array, ArrayBuffer or TypedArray");
        }
        if (body.length > MAX_PROXY_BODY_BYTES)
            throw new IllegalArgumentException("QuickJS proxy body exceeds 8 MiB");
        Map<String,String> headers = new LinkedHashMap<>();
        if (tuple.length() > 3 && !tuple.isNull(3)) {
            Map<?,?> rawHeaders = objectMap(tuple.get(3));
            for (Map.Entry<?,?> entry : rawHeaders.entrySet()) {
                if (!(entry.getKey() instanceof String) || !(entry.getValue() instanceof String))
                    throw new IllegalArgumentException("QuickJS proxy headers must be string pairs");
                String name = ((String) entry.getKey()).trim();
                if (name.isEmpty() || name.indexOf('\r') >= 0 || name.indexOf('\n') >= 0
                        || ((String) entry.getValue()).indexOf('\r') >= 0
                        || ((String) entry.getValue()).indexOf('\n') >= 0)
                    throw new IllegalArgumentException("QuickJS proxy header contains invalid characters");
                headers.put(name, (String) entry.getValue());
            }
        }
        return VodSpiderProxyResponse.from(new Object[]{status, mime,
                new java.io.ByteArrayInputStream(body), headers});
    }

    private String invokeStreamBridge(String method, String token) throws Exception {
        Object value = engine.invokeTimed(timeout(), "__mytvBridge", method,
                f -> {}, () -> {}, token).get(timeout() + 1000, TimeUnit.MILLISECONDS);
        return value == null ? "{}" : String.valueOf(value);
    }

    /** Pulls one generator chunk at a time on the QuickJS executor; the HTTP thread never touches JS values. */
    private final class QuickJsGeneratorInputStream extends InputStream {
        private final String token;
        private final java.util.concurrent.atomic.AtomicBoolean streamClosed =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        private byte[] current = new byte[0];
        private int offset;
        private boolean eof;

        QuickJsGeneratorInputStream(String token) {
            if (token == null || token.isEmpty()) throw new IllegalArgumentException("QuickJS generator token is empty");
            this.token = token;
        }

        @Override public int read() throws java.io.IOException {
            byte[] one = new byte[1];
            int count = read(one, 0, 1);
            return count < 0 ? -1 : one[0] & 0xff;
        }

        @Override public int read(byte[] target, int start, int length) throws java.io.IOException {
            if (target == null) throw new NullPointerException("target");
            if (start < 0 || length < 0 || length > target.length - start)
                throw new IndexOutOfBoundsException();
            if (length == 0) return 0;
            if (streamClosed.get()) return -1;
            int emptyChunks = 0;
            while (offset >= current.length) {
                if (eof || streamClosed.get()) return -1;
                try {
                    String encoded = invokeStreamBridge("streamNext", token);
                    org.json.JSONObject result = new org.json.JSONObject(encoded);
                    if (result.optBoolean("done", false)) {
                        eof = true;
                        return -1;
                    }
                    String base64 = result.optString("base64", "");
                    byte[] next = android.util.Base64.decode(base64, android.util.Base64.NO_WRAP);
                    if (next.length == 0) {
                        if (++emptyChunks > 32) throw new java.io.IOException("QuickJS Spider generator emitted too many empty chunks");
                        continue;
                    }
                    current = next;
                    offset = 0;
                } catch (Exception failure) {
                    close();
                    throw new java.io.IOException("QuickJS Spider stream generator failed", failure);
                }
            }
            int count = Math.min(length, current.length - offset);
            System.arraycopy(current, offset, target, start, count);
            offset += count;
            return count;
        }

        @Override public void close() {
            if (!streamClosed.compareAndSet(false, true)) return;
            try {
                engine.invokeTimed(Math.min(5000L, timeout()), "__mytvBridge", "streamClose",
                        f -> {}, () -> {}, token).get(Math.min(5500L, timeout() + 500L), TimeUnit.MILLISECONDS);
            } catch (Exception ignored) {
                // The owning Spider session still clears all generator handles on close().
            }
            current = new byte[0];
            offset = 0;
            eof = true;
        }
    }

    /** Opens an authenticated, unbuffered upstream media response for a JS Spider. */
    private Map<String,Object> openStream(Object[] args) {
        try {
            ensureOpen();
            String url = arg(args,0);
            Map<?,?> opts = objectMap(args != null && args.length > 1 ? args[1] : null);
            Map<String,String> headers = new LinkedHashMap<>(site.headers);
            Map<?,?> rawHeaders = objectMap(opts.get("headers"));
            for (Map.Entry<?,?> entry : rawHeaders.entrySet())
                if (entry.getKey() != null && entry.getValue() != null)
                    headers.put(String.valueOf(entry.getKey()), String.valueOf(entry.getValue()));
            boolean explicitCookie=hasHeader(headers,"Cookie");
            boolean autoCookie=Boolean.TRUE.equals(opts.get("cookie"))&&!explicitCookie;
            headers = new LinkedHashMap<>(VodSpiderHttpClient.headersForOrigin(site.api, url, headers));
            if(autoCookie) {
                String cookie=getWebCookie(url);
                if(cookie!=null&&!cookie.isEmpty())headers.put("Cookie",cookie);
            }
            VodSpiderHttpClient.StreamResponse response = openStreamFollowingRedirects(url, headers,
                    (int)Math.min(15000, Math.max(500, site.timeoutSeconds * 1000)),autoCookie);
            boolean transferred = false;
            try {
                applyResponseCookies(response.finalUrl,response.headers);
                String token = UUID.randomUUID().toString();
                Map<String,Object> result = new LinkedHashMap<>();
                result.put("code", response.statusCode);
                result.put("url", response.finalUrl);
                result.put("contentType", response.contentType == null ? "application/octet-stream" : response.contentType);
                result.put("headers", response.headers);
                result.put("body", Collections.singletonMap("__mytvStreamToken", token));
                // Session close and response publication share this lock: a stream
                // cannot arrive after close() has already drained the active map.
                transferred = publishProxyStream(proxyStreams, token, response, () -> !closed);
                if (!transferred)
                    throw new IllegalStateException("QuickJS Spider session is closed");
                return result;
            } finally {
                if (!transferred) response.close();
            }
        } catch (Exception failure) {
            throw new CompletionException(failure);
        }
    }

    /** Atomically publishes a newly opened stream unless its owning session is closing. */
    static boolean publishProxyStream(
            Map<String, VodSpiderHttpClient.StreamResponse> active,
            String token, VodSpiderHttpClient.StreamResponse response,
            BooleanSupplier sessionOpen) {
        synchronized (active) {
            if (!sessionOpen.getAsBoolean()) {
                response.close();
                return false;
            }
            active.put(token, response);
            return true;
        }
    }

    /** Reads one bounded chunk for the CatVod net.openStream reader contract. */
    private String readStream(Object[] args) {
        String token = arg(args,0);
        int size = args != null && args.length > 1 && args[1] instanceof Number
                ? ((Number) args[1]).intValue() : 65536;
        if (size < 1 || size > 1048576) throw new IllegalArgumentException("Spider stream read size must be 1..1048576 bytes");
        VodSpiderHttpClient.StreamResponse response = proxyStreams.get(token);
        if (response == null) throw new IllegalStateException("QuickJS stream token is expired or already consumed");
        synchronized (response) {
            if (proxyStreams.get(token) != response)
                throw new IllegalStateException("QuickJS stream token is expired or already consumed");
            try {
                byte[] buffer = new byte[size];
                int count = response.body().read(buffer);
                if (count < 0) {
                    proxyStreams.remove(token, response);
                    response.close();
                    return null;
                }
                if (count == 0) return android.util.Base64.encodeToString(new byte[0], android.util.Base64.NO_WRAP);
                return android.util.Base64.encodeToString(java.util.Arrays.copyOf(buffer, count), android.util.Base64.NO_WRAP);
            } catch (Exception failure) {
                proxyStreams.remove(token, response);
                response.close();
                throw new CompletionException(failure);
            }
        }
    }

    /** Closes a reader unless its one-shot token has already transferred to the player proxy. */
    private boolean closeStream(String token) {
        VodSpiderHttpClient.StreamResponse response = proxyStreams.get(token);
        if (response == null) return false;
        // Do not acquire the readStream monitor here. A network read may be blocked
        // while holding it; StreamResponse.close() disconnects the socket concurrently.
        if (!proxyStreams.remove(token, response)) return false;
        response.close();
        return true;
    }

    /** Follows only bounded HTTP redirects and revalidates credentials at every origin boundary. */
    private VodSpiderHttpClient.StreamResponse openStreamFollowingRedirects(
            String address, Map<String,String> requestHeaders, int timeoutMs, boolean autoCookie) throws Exception {
        String current = address;
        for (int hop = 0; hop <= 5; hop++) {
            Map<String,String> headers = new LinkedHashMap<>(
                    VodSpiderHttpClient.headersForOrigin(site.api, current, requestHeaders));
            if(autoCookie) {
                String cookie=getWebCookie(current);
                if(cookie!=null&&!cookie.isEmpty())headers.put("Cookie",cookie);
            }
            VodSpiderHttpClient.StreamResponse response =
                    VodSpiderHttpClient.openStream(current, headers, null, timeoutMs);
            applyResponseCookies(response.finalUrl,response.headers);
            int status = response.statusCode;
            boolean redirect = status == 301 || status == 302 || status == 303
                    || status == 307 || status == 308;
            if (!redirect) return response;
            String location = null;
            for (Map.Entry<String,String> entry : response.headers.entrySet()) {
                if ("location".equalsIgnoreCase(entry.getKey())) {
                    location = entry.getValue();
                    break;
                }
            }
            if (location == null || location.trim().isEmpty()) return response;
            if (hop == 5) {
                response.close();
                throw new java.io.IOException("Spider media redirect limit exceeded");
            }
            final String next;
            final Map<String,String> nextHeaders;
            try {
                next = java.net.URI.create(current).resolve(location.trim()).toString();
                VodSpiderHttpClient.validateHttpUrl(next);
                nextHeaders = VodSpiderHttpClient.headersForOrigin(current, next, headers);
            } catch (Exception invalidRedirect) {
                response.close();
                throw invalidRedirect;
            }
            response.close();
            current = next;
            headers = nextHeaders;
        }
        throw new java.io.IOException("Spider media redirect limit exceeded");
    }

    /** Transfers stream ownership exactly once from the JS token to the player proxy. */
    private InputStream takeProxyStream(String token) {
        if (token == null || token.isEmpty()) throw new IllegalArgumentException("QuickJS stream token is required");
        VodSpiderHttpClient.StreamResponse response = proxyStreams.remove(token);
        if (response == null) throw new IllegalStateException("QuickJS stream token is expired or already consumed");
        return response.body();
    }

    private Object request(Object[] args){
        try{
            String url=arg(args,0);
            Map<?,?> opts=objectMap(args.length>1?args[1]:null);
            String method=String.valueOf(opts.containsKey("method")?opts.get("method"):"GET");
            Map<String,String> headers=new LinkedHashMap<>(site.headers);
            Map<?,?> rawHeaders=objectMap(opts.get("headers"));
            for(Map.Entry<?,?> e:rawHeaders.entrySet())
                if(e.getKey()!=null&&e.getValue()!=null)headers.put(String.valueOf(e.getKey()),String.valueOf(e.getValue()));
            headers=new LinkedHashMap<>(VodSpiderHttpClient.headersForOrigin(site.api,url,headers));
            if(Boolean.TRUE.equals(opts.get("cookie")) && !hasHeader(headers,"Cookie")) {
                String cookie=getWebCookie(url);
                if(cookie!=null&&!cookie.isEmpty()) headers.put("Cookie",cookie);
            }
            Object rawBody=opts.get("body");
            byte[] body="POST".equalsIgnoreCase(method)?requestBodyBytes(rawBody):null;
            VodSpiderHttpClient.Response response=VodSpiderHttpClient.request(url,method,headers,body,null,
                (int)Math.min(15000,Math.max(500,opts.get("timeout") instanceof Number?((Number)opts.get("timeout")).intValue():site.timeoutSeconds*1000)),4*1024*1024);
            applyResponseCookies(response.finalUrl,response.headers);
            Map<String,Object> result=new LinkedHashMap<>();
            result.put("code",response.statusCode);result.put("url",response.finalUrl);
            int bufferMode=opts.get("buffer") instanceof Number?((Number)opts.get("buffer")).intValue():0;
            if(bufferMode<0||bufferMode>3)throw new IllegalArgumentException("Spider response buffer mode must be 0..3");
            if(bufferMode==0)result.put("content",response.bodyUtf8());
            else result.put("contentBase64",android.util.Base64.encodeToString(response.body,android.util.Base64.NO_WRAP));
            result.put("headers",response.headers);
            result.put("contentType",response.contentType==null?"":response.contentType);
            return result;
        }catch(Exception e){throw new CompletionException(e);}
    }

    static boolean hasHeader(Map<String,String> headers,String name) {
        if(headers==null||name==null)return false;
        for(String key:headers.keySet())if(key!=null&&name.equalsIgnoreCase(key))return true;
        return false;
    }

    static String validateCookieValue(String cookie) {
        if(cookie==null)throw new IllegalArgumentException("Cookie value is required");
        String value=cookie.trim();
        if(value.isEmpty()||value.length()>4096)
            throw new IllegalArgumentException("Cookie value must contain 1..4096 characters");
        for(int i=0;i<value.length();i++)if(Character.isISOControl(value.charAt(i)))
            throw new IllegalArgumentException("Cookie value contains a control character");
        return value;
    }

    private static String getWebCookie(String url) {
        VodSpiderHttpClient.validateHttpUrl(url);
        String value=CookieManager.getInstance().getCookie(url);
        return value==null?"":value;
    }

    private static boolean setWebCookie(String url,String cookie) {
        VodSpiderHttpClient.validateHttpUrl(url);
        CookieManager manager=CookieManager.getInstance();
        manager.setCookie(url,validateCookieValue(cookie));
        manager.flush();
        return true;
    }

    private static void applyResponseCookies(String url,Map<String,String> headers) {
        if(url==null||headers==null)return;
        String values=null;
        for(Map.Entry<String,String> entry:headers.entrySet())
            if(entry.getKey()!=null&&"set-cookie".equalsIgnoreCase(entry.getKey())) {
                values=entry.getValue();break;
            }
        if(values==null||values.isEmpty())return;
        CookieManager manager=CookieManager.getInstance();
        for(String value:values.split("\\n")) {
            String cookie=value.trim();
            if(!cookie.isEmpty())manager.setCookie(url,cookie);
        }
        manager.flush();
    }

    /** Decode CatVod proxy Base64 bodies without Android framework dependencies in host tests. */
    static byte[] decodeProxyBase64Body(String input) {
        if (input == null) throw new IllegalArgumentException("QuickJS proxy Base64 body is required");
        long maxEncoded = ((long) MAX_PROXY_BODY_BYTES + 2L) / 3L * 4L + 4L;
        if (input.length() > maxEncoded + 7L)
            throw new IllegalArgumentException("QuickJS proxy Base64 body exceeds 8 MiB");
        String value = input.startsWith("base64,") ? input.substring(7) : input;
        return decodeBase64Body(value, MAX_PROXY_BODY_BYTES);
    }

    /** Small API-23-safe Base64 decoder; avoids Android framework calls in host unit tests. */
    private static byte[] decodeBase64Body(String input) {
        return decodeBase64Body(input, 4 * 1024 * 1024);
    }

    private static byte[] decodeBase64Body(String input, int maxBytes) {
        StringBuilder clean = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t') continue;
            clean.append(c);
        }
        String value = clean.toString();
        if ((value.length() & 3) != 0) throw new IllegalArgumentException("Invalid Base64 request body");
        int padding = value.endsWith("==") ? 2 : value.endsWith("=") ? 1 : 0;
        long outputLength = ((long) value.length() / 4) * 3 - padding;
        if (outputLength < 0 || outputLength > maxBytes)
            throw new IllegalArgumentException("Spider Base64 body exceeds configured limit");
        byte[] output = new byte[(int) outputLength];
        int out = 0;
        for (int i = 0; i < value.length(); i += 4) {
            int a = base64Digit(value.charAt(i));
            int b = base64Digit(value.charAt(i + 1));
            boolean last = i + 4 == value.length();
            char c2 = value.charAt(i + 2), c3 = value.charAt(i + 3);
            int c = c2 == '=' ? 0 : base64Digit(c2);
            int d = c3 == '=' ? 0 : base64Digit(c3);
            if (a < 0 || b < 0 || c < 0 || d < 0
                    || (!last && (c2 == '=' || c3 == '=')) || (c2 == '=' && c3 != '=')) {
                throw new IllegalArgumentException("Invalid Base64 request body");
            }
            int bits = (a << 18) | (b << 12) | (c << 6) | d;
            if (out < output.length) output[out++] = (byte) (bits >>> 16);
            if (out < output.length) output[out++] = (byte) (bits >>> 8);
            if (out < output.length) output[out++] = (byte) bits;
        }
        return output;
    }

    private static int base64Digit(char value) {
        if (value >= 'A' && value <= 'Z') return value - 'A';
        if (value >= 'a' && value <= 'z') return value - 'a' + 26;
        if (value >= '0' && value <= '9') return value - '0' + 52;
        if (value == '+') return 62;
        if (value == '/') return 63;
        return -1;
    }

    /** Converts CatVod binary POST values without String.valueOf(array) corruption. */
    static byte[] requestBodyBytes(Object value) throws Exception {
        if (value == null) return null;
        if (value instanceof byte[]) {
            byte[] bytes = ((byte[]) value).clone();
            if (bytes.length > 4 * 1024 * 1024) throw new IllegalArgumentException("Spider request body exceeds 4 MiB");
            return bytes;
        }
        if (value instanceof String) {
            byte[] bytes = ((String) value).getBytes(StandardCharsets.UTF_8);
            if (bytes.length > 4 * 1024 * 1024) throw new IllegalArgumentException("Spider request body exceeds 4 MiB");
            return bytes;
        }
        if (value instanceof Map) {
            Map<?,?> object = (Map<?,?>) value;
            Object encodedValue = object.get("base64");
            if (encodedValue == null) throw new IllegalArgumentException("Spider binary body object requires base64");
            String encoded = String.valueOf(encodedValue);
            if (encoded.length() > ((4 * 1024 * 1024 + 2) / 3) * 4 + 4)
                throw new IllegalArgumentException("Spider request body exceeds 4 MiB");
            byte[] bytes = decodeBase64Body(encoded);
            if (bytes.length > 4 * 1024 * 1024) throw new IllegalArgumentException("Spider request body exceeds 4 MiB");
            return bytes;
        }
        if (value instanceof QuickJS.Json) {
            String json = ((QuickJS.Json) value).text().trim();
            if (json.startsWith("[")) value = new org.json.JSONArray(json);
            else if (json.startsWith("{")) {
                org.json.JSONObject object = new org.json.JSONObject(json);
                if (!object.has("base64")) throw new IllegalArgumentException("Spider binary body object requires base64");
                String encoded = object.getString("base64");
                if (encoded.length() > ((4 * 1024 * 1024 + 2) / 3) * 4 + 4)
                    throw new IllegalArgumentException("Spider request body exceeds 4 MiB");
                byte[] bytes = decodeBase64Body(encoded);
                if (bytes.length > 4 * 1024 * 1024) throw new IllegalArgumentException("Spider request body exceeds 4 MiB");
                return bytes;
            } else if (json.startsWith("\"")) {
                value = new org.json.JSONTokener(json).nextValue();
                if (value instanceof String) return requestBodyBytes(value);
                throw new IllegalArgumentException("Spider request body JSON string is invalid");
            } else {
                throw new IllegalArgumentException("Spider request body must be text, bytes or byte array");
            }
        }
        final int size;
        if (value instanceof org.json.JSONArray) size = ((org.json.JSONArray) value).length();
        else if (value instanceof java.util.List) size = ((java.util.List<?>) value).size();
        else throw new IllegalArgumentException("Spider request body must be text, bytes or byte array");
        if (size > 4 * 1024 * 1024) throw new IllegalArgumentException("Spider request body exceeds 4 MiB");
        byte[] bytes = new byte[size];
        for (int i = 0; i < size; i++) {
            Object item = value instanceof org.json.JSONArray
                    ? ((org.json.JSONArray) value).get(i) : ((java.util.List<?>) value).get(i);
            if (!(item instanceof Number)) throw new IllegalArgumentException("Spider binary body entries must be integers");
            double number = ((Number) item).doubleValue();
            if (number < 0 || number > 255 || number != Math.rint(number))
                throw new IllegalArgumentException("Spider binary body byte is outside 0..255");
            bytes[i] = (byte) ((int) number);
        }
        return bytes;
    }

    private static Map<?,?> objectMap(Object value) throws Exception {
        if(value instanceof Map)return (Map<?,?>)value;
        org.json.JSONObject object=null;
        if(value instanceof QuickJS.Json)object=new org.json.JSONObject(((QuickJS.Json)value).text());
        else if(value instanceof org.json.JSONObject)object=(org.json.JSONObject)value;
        if(object==null)return Collections.emptyMap();
        Map<String,Object> result=new LinkedHashMap<>();
        for(java.util.Iterator<String> it=object.keys();it.hasNext();){String key=it.next();result.put(key,object.get(key));}
        return result;
    }
    private static String arg(Object[] a,int i){return a!=null&&i<a.length&&a[i]!=null?String.valueOf(a[i]):"";}
    private static boolean boolArg(Object[] a,int i){return a!=null&&i<a.length&&Boolean.TRUE.equals(a[i]);}
    private static String js(String s){
        StringBuilder b=new StringBuilder("\"");
        for(int i=0;i<s.length();i++){char c=s.charAt(i);
            if(c=='\\'||c=='"')b.append('\\').append(c);
            else if(c=='\n')b.append("\\n");else if(c=='\r')b.append("\\r");
            else if(c=='\t')b.append("\\t");else if(c<32)b.append(String.format("\\u%04x",(int)c));
            else b.append(c);}
        return b.append('"').toString();
    }
    private long timeout(){return Math.min(30000L,Math.max(1000L,site.timeoutSeconds*1000L));}
    private void ensureOpen(){if(closed)throw new IllegalStateException("QuickJS Spider session is closed");}
    @Override public synchronized void close(){
        if(closed)return;closed=true;
        try{engine.invokeTimed(5000,"__mytvBridge","danmakuStopAll",f->{},()->{}).get(5500,TimeUnit.MILLISECONDS);}
        catch(Exception ignored){}
        danmakuCallbacks.clear();
        try{engine.invokeTimed(2000,"__mytvBridge","streamCloseAll",f->{},()->{}).get(2500,TimeUnit.MILLISECONDS);}
        catch(Exception ignored){}
        try{engine.invokeTimed(2000,"__mytvBridge","call",f->{},()->{},"destroy",(Object)new Object[0]).get(2500,TimeUnit.MILLISECONDS);}
        catch(Exception ignored){}
        synchronized (this) {
            for (String endpoint : localProxyUrls.values())
                VodSpiderJavaRuntime.unregisterProxyEndpoint(site.key, endpoint);
            localProxyUrls.clear();
        }
        netBridge.close();
        List<VodSpiderHttpClient.StreamResponse> activeStreams;
        synchronized (proxyStreams) {
            activeStreams = new ArrayList<>(proxyStreams.values());
            proxyStreams.clear();
        }
        for (VodSpiderHttpClient.StreamResponse stream : activeStreams) stream.close();
        synchronized(local){local.clear();}modules.clear();engine.close();
    }
}