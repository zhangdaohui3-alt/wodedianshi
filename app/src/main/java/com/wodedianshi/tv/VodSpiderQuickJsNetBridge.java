package com.wodedianshi.tv;

import android.webkit.CookieManager;
import android.system.Os;

import com.fongmi.quickjs.QuickJS;
import com.github.catvod.net.Net;
import com.github.catvod.net.NetSocket;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;

/**
 * Owns the CatVod Net instances exposed to one QuickJS Spider runtime.
 * WebSocket callbacks are marshalled back to the QuickJS thread by an
 * asynchronous, bounded event queue; OkHttp callback threads never touch JS.
 */
final class VodSpiderQuickJsNetBridge implements AutoCloseable {
    private static final int MAX_EVENTS = 256;

    private static final String BRIDGE_JS =
            "(function(){const root=globalThis.__mytvCatVodHost.net;"+
            "const decode=s=>{const a='ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';let out=[],v=0,b=0;for(const ch of String(s||'')){if(ch==='=')break;const n=a.indexOf(ch);if(n<0)continue;v=(v<<6)|n;b+=6;if(b>=8){b-=8;out.push((v>>b)&255)}}return new Uint8Array(out)};"+
            "const make=(id,owned)=>{const cache=new Map(),pending=new Map(),generations=new Map(),persistedKeys=new Set();let cacheClosed=false;const clone=v=>v==null?v:JSON.parse(JSON.stringify(v));const siteKey=String(globalThis.__mytvCatVodHost.siteKey||'default');const persistentKey=key=>'__catvod_ttl__:'+siteKey+':'+key;const indexKey='__catvod_ttl_keys__:'+siteKey;try{const stored=globalThis.__mytvCatVodHost.local.get(indexKey);if(Array.isArray(stored))for(const key of stored)persistedKeys.add(String(key))}catch(ignore){}const persistedGet=key=>{try{return globalThis.__mytvCatVodHost.local.get(persistentKey(key))}catch(ignore){return null}};const persistedSet=(key,value)=>{try{globalThis.__mytvCatVodHost.local.set(persistentKey(key),value);persistedKeys.add(key);globalThis.__mytvCatVodHost.local.set(indexKey,Array.from(persistedKeys))}catch(ignore){}};const persistedDelete=key=>{try{globalThis.__mytvCatVodHost.local.delete(persistentKey(key))}catch(ignore){}persistedKeys.delete(key);try{globalThis.__mytvCatVodHost.local.set(indexKey,Array.from(persistedKeys))}catch(ignore){}};const load=(key,options,loader)=>{if(cacheClosed)throw new Error('Spider cache is closed');const ttl=Number(options&&options.ttl);if(!Number.isFinite(ttl)||ttl<0)throw new TypeError('net.cached requires a non-negative ttl');if(owned&&options&&options.persist===true)throw new Error('Session TTL cache does not support persist');if(typeof loader!=='function')throw new TypeError('net.cached requires a loader');let current=cache.get(key);if(!current&&options&&options.persist===true){current=persistedGet(key);if(current)cache.set(key,current)}const now=Date.now();if(ttl>0&&current&&current.expires>now)return Promise.resolve(clone(current.value));const run=()=>{if(pending.has(key))return pending.get(key);const generation=generations.get(key)||0;const task=Promise.resolve().then(loader).then(value=>{if(!cacheClosed&&ttl>0&&(generations.get(key)||0)===generation){const item={value:clone(value),expires:Date.now()+ttl};cache.set(key,item);if(options&&options.persist===true&&!owned)persistedSet(key,item)};return clone(value)}).finally(()=>{if(pending.get(key)===task)pending.delete(key)});pending.set(key,task);return task};if(current&&options.stale!==false){run().catch(()=>{});return Promise.resolve(clone(current.value))}return run()};const api={"+
            "getUserAgent:()=>mytvNetBridgeUserAgent(id),getCookie:url=>mytvNetBridgeCookieGet(id,url),setCookie:(url,cookie)=>mytvNetBridgeCookieSet(id,url,cookie),"+
            "req:async(url,opt={})=>{const r=JSON.parse(await mytvNetBridgeReq(id,url,JSON.stringify(opt||{})));const mode=Number(opt.buffer)||0;if((mode===1||mode===3)&&typeof r.content==='string'){const bytes=decode(r.content);r.content=mode===1?bytes:bytes.buffer}return r},"+
            "json:async(url,opt={})=>{const r=await api.req(url,opt);if(Number(r.code)<200||Number(r.code)>=300)throw new Error('HTTP '+r.code+' '+String(r.content||'').slice(0,512));return JSON.parse(r.content)},"+
            "openStream:async(url,opt={})=>{const owner=globalThis.__mytvCatVodActiveGenerator;const r=JSON.parse(await mytvNetSessionStreamOpen(id,url,JSON.stringify(opt||{})));if(owner){const readers=globalThis.__mytvCatVodGeneratorReaders.get(owner);if(readers)readers.add(r.token)}let closed=false;return {code:r.code,contentType:r.contentType,headers:r.headers,read:async(size=65536)=>{if(closed)return null;const chunk=await mytvNetSessionStreamRead(r.token,size);if(chunk==='EOF'){closed=true;if(owner){const readers=globalThis.__mytvCatVodGeneratorReaders.get(owner);if(readers)readers.delete(r.token)}return null}return decode(chunk).buffer},close:()=>{if(closed)return false;closed=true;if(owner){const readers=globalThis.__mytvCatVodGeneratorReaders.get(owner);if(readers)readers.delete(r.token)}return mytvNetSessionStreamClose(r.token)}}},"+
            "ws:async(url,opt={})=>{const r=JSON.parse(await mytvNetBridgeWs(id,url,JSON.stringify(opt||{})));const mode=Number(opt.buffer)||0;if((mode===1||mode===3)&&typeof r.content==='string'){const bytes=decode(r.content);r.content=mode===1?bytes:bytes.buffer}return r},"+
            "connect:(url,opt,callback)=>{if(typeof callback!=='function')throw new TypeError('net.connect callback is required');const token=mytvNetSocketCreate(id,url,JSON.stringify(opt||{}));const socket={send:value=>{if(typeof value==='string')return mytvNetSocketSend(token,value);const view=value instanceof ArrayBuffer?new Uint8Array(value):ArrayBuffer.isView(value)?new Uint8Array(value.buffer,value.byteOffset,value.byteLength):value;return mytvNetSocketSend(token,Array.from(view))},close:()=>mytvNetSocketClose(token),cancel:()=>mytvNetSocketCancel(token)};(async()=>{try{while(true){const raw=await mytvNetSocketNext(token,20000);if(!raw)continue;const event=JSON.parse(raw);if(event.type==='message'&&event.binary)event.content=decode(event.base64);try{callback(socket,event)}catch(e){socket.cancel();break}if(event.type==='close')break}}catch(e){try{callback(socket,{type:'error',error:String(e&&e.message||e)})}catch(ignore){}socket.cancel()}})();return socket},"+
            "session:()=>make(mytvNetSessionCreate(),true),"+
            "batch:async(items,limit=4)=>{const n=Math.max(1,Math.min(16,Number(limit)||4)),out=new Array(items.length);let i=0;await Promise.all(Array.from({length:Math.min(n,items.length)},async()=>{while(i<items.length){const k=i++,item=items[k]||{};try{out[k]=await api.req(item.url,item.options||{})}catch(e){out[k]={code:0,content:'',headers:{},error:String(e&&e.message||e)}}}}));return out},"+
            "map:async(items,mapper,limit=4)=>{const n=Math.max(1,Math.min(16,Number(limit)||4)),out=new Array(items.length);let i=0,failure=null;await Promise.all(Array.from({length:Math.min(n,items.length)},async()=>{while(!failure&&i<items.length){const k=i++;try{out[k]=await mapper(items[k],k)}catch(e){failure=e}}}));if(failure)throw failure;return out},"+
            "cached:(key,opt,loader)=>load(String(key),opt||{},loader),peek:key=>{const k=String(key);let item=cache.get(k);if(!item)item=persistedGet(k);if(item)cache.set(k,item);return item?clone(item.value):null},refresh:(key,opt,loader)=>{const k=String(key);cache.delete(k);pending.delete(k);if(opt&&opt.persist===true&&!owned)persistedDelete(k);generations.set(k,(generations.get(k)||0)+1);load(k,opt||{},loader).catch(()=>{});return undefined},clearCache:key=>{if(key==null){try{const stored=globalThis.__mytvCatVodHost.local.get(indexKey);if(Array.isArray(stored))for(const k of stored)persistedKeys.add(String(k))}catch(ignore){}for(const k of new Set([...cache.keys(),...pending.keys(),...persistedKeys])){generations.set(k,(generations.get(k)||0)+1);persistedDelete(k)}cache.clear();pending.clear();try{globalThis.__mytvCatVodHost.local.delete(indexKey)}catch(ignore){}}else{const k=String(key);generations.set(k,(generations.get(k)||0)+1);cache.delete(k);pending.delete(k);persistedDelete(k)}return true},"+
            "sleep:ms=>mytvNetBridgeSleep(id,Math.max(0,Math.min(86400000,Number(ms)||0))),download:(url,path,opt={})=>mytvNetBridgeDownload(id,url,path,JSON.stringify(opt||{})),"+
            "stream:async(source,opt={})=>{if(typeof source==='string'){const r=await api.openStream(source,opt);return {code:r.code,contentType:r.contentType,headers:r.headers,stream:r}}const iterator=source&&typeof source[Symbol.asyncIterator]==='function'?source[Symbol.asyncIterator]():source&&typeof source[Symbol.iterator]==='function'?source[Symbol.iterator]():null;if(!iterator)throw new TypeError('net.stream expects a URL, iterable or async iterable');const streamId=String(++globalThis.__mytvCatVodStreamSeq);globalThis.__mytvCatVodStreams.set(streamId,iterator);globalThis.__mytvCatVodGeneratorReaders.set(streamId,new Set());return {contentType:'application/octet-stream',stream:{__mytvGeneratorToken:streamId}}},"+
            "close:()=>{if(owned){cacheClosed=true;cache.clear();pending.clear();mytvNetSessionClose(id)}return true}};return api};"+
            "const rootApi=make('root',false);root.getUserAgent=rootApi.getUserAgent;root.ws=rootApi.ws;root.connect=rootApi.connect;root.cached=rootApi.cached;root.peek=rootApi.peek;root.refresh=rootApi.refresh;root.clearCache=rootApi.clearCache;root.download=rootApi.download;root.session=()=>make(mytvNetSessionCreate(),true);})();";
    private static final ScheduledExecutorService TIMER = Executors.newScheduledThreadPool(1, r -> { Thread t = new Thread(r, "MyTV-QuickJS-Net-Timer"); t.setDaemon(true); return t; });
    private static final ExecutorService IO = Executors.newCachedThreadPool(r -> {
        Thread thread = new Thread(r, "MyTV-QuickJS-Net");
        thread.setDaemon(true);
        return thread;
    });

    private final Net root;
    private final String entryUrl;
    private final Map<String, String> siteHeaders;
    private final Map<String, Net> sessions = new ConcurrentHashMap<>();
    private final Map<String, SocketState> sockets = new ConcurrentHashMap<>();
    private final Map<String, StreamState> streams = new ConcurrentHashMap<>();
    private final Map<String, WaitState> waits = new ConcurrentHashMap<>();
    private volatile boolean closed;

    VodSpiderQuickJsNetBridge(String siteKey, String entryUrl, Map<String, String> siteHeaders) {
        this.entryUrl = entryUrl;
        this.siteHeaders = siteHeaders == null ? java.util.Collections.emptyMap()
                : new java.util.LinkedHashMap<>(siteHeaders);
        CookieManager manager = CookieManager.getInstance();
        root = new Net(new Net.Cookies() {
            @Override public String getCookie(String url) {
                String value = manager.getCookie(url);
                return value == null ? "" : value;
            }
            @Override public boolean setCookie(String url, String cookie) {
                if (url == null || cookie == null) return false;
                manager.setCookie(url, cookie);
                manager.flush();
                return true;
            }
        }, siteKey);
    }

    void install(QuickJS engine) {
        engine.bind("mytvNetSessionCreate", args -> createSession()).join();
        engine.bind("mytvNetSessionClose", args -> closeSession(arg(args, 0))).join();
        engine.bindAsync("mytvNetBridgeReq", args -> CompletableFuture.supplyAsync(
                () -> request(arg(args, 0), arg(args, 1), arg(args, 2)), IO)).join();
        engine.bindAsync("mytvNetBridgeWs", args -> CompletableFuture.supplyAsync(
                () -> webSocket(arg(args, 0), arg(args, 1), arg(args, 2)), IO)).join();
        engine.bindAsync("mytvNetBridgeDownload", args -> CompletableFuture.supplyAsync(
                () -> download(arg(args, 0), arg(args, 1), arg(args, 2), arg(args, 3)), IO)).join();
        engine.bindAsync("mytvNetBridgeSleep", args -> CompletableFuture.supplyAsync(
                () -> sleep(arg(args, 0), numberArg(args, 1, 0)), IO)).join();
        engine.bindAsync("mytvNetSessionStreamOpen", args -> CompletableFuture.supplyAsync(
                () -> openStream(arg(args, 0), arg(args, 1), arg(args, 2)), IO)).join();
        engine.bindAsync("mytvNetSessionStreamRead", args -> CompletableFuture.supplyAsync(
                () -> readStream(arg(args, 0), numberArg(args, 1, 65536)), IO)).join();
        engine.bind("mytvNetSessionStreamClose", args -> closeStream(arg(args, 0))).join();
        engine.bind("mytvNetBridgeUserAgent", args -> userAgent(arg(args, 0))).join();
        engine.bind("mytvNetBridgeCookieGet", args -> cookieGet(arg(args, 0), arg(args, 1))).join();
        engine.bind("mytvNetBridgeCookieSet", args -> cookieSet(arg(args, 0), arg(args, 1), arg(args, 2))).join();
        engine.bind("mytvNetSocketCreate", args -> connect(arg(args, 0), arg(args, 1), arg(args, 2))).join();
        engine.bindAsync("mytvNetSocketNext", args -> CompletableFuture.supplyAsync(
                () -> nextEvent(arg(args, 0), numberArg(args, 1, 20000)), IO)).join();
        engine.bind("mytvNetSocketSend", args -> send(arg(args, 0), args.length > 1 ? args[1] : null)).join();
        engine.bind("mytvNetSocketClose", args -> closeSocket(arg(args, 0), false)).join();
        engine.bind("mytvNetSocketCancel", args -> closeSocket(arg(args, 0), true)).join();
        engine.evaluate(BRIDGE_JS, "<mytv-net-bridge>").join();
    }

    private String createSession() {
        ensureOpen();
        String id = UUID.randomUUID().toString();
        sessions.put(id, root.session());
        return id;
    }

    private boolean closeSession(String id) {
        Net session = sessions.remove(id);
        if (session != null) {
            cancelWaits(id);
            cancelSessionSockets(id);
            for (Map.Entry<String, StreamState> entry : streams.entrySet())
                if (id.equals(entry.getValue().ownerId)) closeStream(entry.getKey());
            session.close();
        }
        return session != null;
    }

    private void cancelSessionSockets(String ownerId) {
        for (Map.Entry<String, SocketState> entry : sockets.entrySet()) {
            SocketState state = entry.getValue();
            if (!ownerId.equals(state.ownerId)) continue;
            state.closed = true;
            if (state.socket != null) state.socket.cancel();
            state.events.clear();
            state.events.offerLast("{\"type\":\"close\",\"code\":1000,\"reason\":\"session closed\"}");
        }
    }

    /** Parse CatVod byte limits without silently truncating fractional or string values. */
    static long positiveLongOption(org.json.JSONObject options, String key, long fallback) {
        if (options == null || !options.has(key)) return fallback;
        Object raw = options.opt(key);
        if (!(raw instanceof Number))
            throw new IllegalArgumentException("Spider download " + key + " must be an integer");
        try {
            long value = new java.math.BigDecimal(raw.toString()).longValueExact();
            if (value <= 0)
                throw new IllegalArgumentException("Spider download " + key + " must be positive");
            return value;
        } catch (NumberFormatException | ArithmeticException invalid) {
            throw new IllegalArgumentException("Spider download " + key + " must be a positive integer", invalid);
        }
    }

    private String download(String id, String url, String relativePath, String optionsJson) {
        ensureOpen();
        if (relativePath == null || relativePath.trim().isEmpty())
            throw new IllegalArgumentException("Spider download path is required");
        try {
            File rootDir = com.github.catvod.Runtime.context().getCacheDir().getCanonicalFile();
            File target = new File(rootDir, relativePath).getCanonicalFile();
            String rootPath = rootDir.getPath() + File.separator;
            if (!target.getPath().startsWith(rootPath))
                throw new SecurityException("Spider download path escaped app cache");
            File parent = target.getParentFile();
            if (parent == null || !parent.isDirectory())
                throw new IllegalArgumentException("Spider download parent directory must exist");

            org.json.JSONObject options = optionsJson == null || optionsJson.isEmpty()
                    ? new org.json.JSONObject() : new org.json.JSONObject(optionsJson);
            // CatVod's contract leaves the transfer unbounded unless maxBytes is supplied.
            // Keep the limit long-sized so large VOD assets are not silently truncated at 256 MiB.
            long maxBytes = positiveLongOption(options, "maxBytes", Long.MAX_VALUE);
            long expectedSize = positiveLongOption(options, "size", 0L);
            if (expectedSize > maxBytes)
                throw new IllegalArgumentException("Spider download size exceeds maxBytes");

            Net.StreamResult response = net(id).requestStreamAsync(url,
                    com.github.catvod.net.NetOptions.from(optionsFor(url, optionsJson))).join();
            File temporary;
            try {
                temporary = File.createTempFile("mytv-spider-", ".part", parent);
            } catch (Exception failure) {
                try { response.close(); } catch (Exception ignored) { }
                throw failure;
            }
            String streamToken = UUID.randomUUID().toString();
            StreamState streamState = new StreamState(id, response);
            streams.put(streamToken, streamState);
            boolean committed = false;
            try (Net.StreamResult owned = response;
                 InputStream input = owned;
                 FileOutputStream output = new FileOutputStream(temporary, false)) {
                byte[] buffer = new byte[32768];
                long written = 0;
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (count > maxBytes - written)
                        throw new IllegalStateException("Spider download exceeded maxBytes");
                    written += count;
                    output.write(buffer, 0, count);
                }
                if (expectedSize > 0 && written != expectedSize)
                    throw new IllegalStateException("Spider download size mismatch: expected "
                            + expectedSize + ", received " + written);
                output.getFD().sync();
                Os.rename(temporary.getAbsolutePath(), target.getAbsolutePath());
                committed = true;
            } finally {
                streams.remove(streamToken, streamState);
                try { response.close(); } catch (Exception ignored) { }
                if (!committed) {
                    //noinspection ResultOfMethodCallIgnored
                    temporary.delete();
                }
            }
            return target.getAbsolutePath();
        } catch (Exception failure) {
            throw new IllegalStateException("Spider download failed", failure);
        }
    }

    private boolean sleep(String ownerId, int millis) {
        ensureOpen();
        if (millis < 0 || millis > 86400000) throw new IllegalArgumentException("Spider sleep must be 0..86400000 ms");
        String token = UUID.randomUUID().toString();
        WaitState state = new WaitState(ownerId);
        waits.put(token, state);
        state.future = TIMER.schedule(state.latch::countDown, millis, TimeUnit.MILLISECONDS);
        try {
            state.latch.await();
            if (state.cancelled || closed) throw new java.util.concurrent.CancellationException("Spider sleep cancelled");
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new java.util.concurrent.CancellationException("Spider sleep interrupted");
        } finally {
            waits.remove(token, state);
        }
    }

    private void cancelWaits(String ownerId) {
        for (Map.Entry<String, WaitState> entry : waits.entrySet()) {
            WaitState state = entry.getValue();
            if (ownerId.equals(state.ownerId) && waits.remove(entry.getKey(), state)) {
                state.cancelled = true;
                if (state.future != null) state.future.cancel(false);
                state.latch.countDown();
            }
        }
    }

    private String openStream(String id, String url, String options) {
        try {
            Net owner = net(id);
            Net.StreamResult response = owner.requestStreamAsync(url,
                    com.github.catvod.net.NetOptions.from(optionsFor(url, options))).join();
            String token = UUID.randomUUID().toString();
            streams.put(token, new StreamState(id, response));
            org.json.JSONObject result = new org.json.JSONObject();
            result.put("token", token);
            result.put("code", response.code);
            result.put("contentType", response.contentType);
            result.put("headers", new org.json.JSONObject(response.headers));
            return result.toString();
        } catch (Exception failure) {
            throw new IllegalStateException("Spider stream open failed", failure);
        }
    }

    private String readStream(String token, int size) {
        if (size < 1 || size > 1048576) throw new IllegalArgumentException("Spider stream read size must be 1..1048576 bytes");
        StreamState state = streams.get(token);
        if (state == null) throw new IllegalStateException("Spider stream is closed or unknown");
        synchronized (state) {
            if (streams.get(token) != state) throw new IllegalStateException("Spider stream is closed or unknown");
            try {
                byte[] buffer = new byte[size];
                int count = state.response.read(buffer);
                if (count < 0) { closeStream(token); return "EOF"; }
                return android.util.Base64.encodeToString(java.util.Arrays.copyOf(buffer, count), android.util.Base64.NO_WRAP);
            } catch (Exception failure) {
                closeStream(token);
                throw new IllegalStateException("Spider stream read failed", failure);
            }
        }
    }

    private boolean closeStream(String token) {
        StreamState state = streams.remove(token);
        if (state == null) return false;
        try { state.response.close(); } catch (Exception ignored) {}
        return true;
    }

    private String request(String id, String url, String options) {
        try {
            Object[] parts = net(id).reqParts(url, options == null || options.isEmpty() ? "{}" : options);
            org.json.JSONObject result = new org.json.JSONObject(String.valueOf(parts[0]));
            Object content = parts[1];
            if (content instanceof byte[])
                content = android.util.Base64.encodeToString((byte[]) content, android.util.Base64.NO_WRAP);
            result.put("content", content == null ? "" : content);
            return result.toString();
        } catch (Exception failure) {
            throw new IllegalStateException("Spider HTTP request failed", failure);
        }
    }

    private String webSocket(String id, String url, String options) {
        return net(id).ws(url, optionsFor(url, options));
    }

    private String userAgent(String id) {
        return net(id).getUserAgent();
    }

    private String cookieGet(String id, String url) {
        return net(id).getCookie(url);
    }

    private boolean cookieSet(String id, String url, String cookie) {
        return net(id).setCookie(url, cookie);
    }

    private String connect(String id, String url, String options) {
        Net owner = net(id);
        String token = UUID.randomUUID().toString();
        SocketState state = new SocketState(id);
        sockets.put(token, state);
        try {
            state.socket = owner.connect(url, optionsFor(url, options),
                    (socket, event) -> {
                        if (state.closed) return;
                        String encoded = encodeEvent(event);
                        if (!state.events.offerLast(encoded)) {
                            state.closed = true;
                            socket.cancel();
                            state.events.clear();
                            state.events.offerLast("{\"type\":\"error\",\"error\":\"WebSocket callback queue exceeded 256 events\"}");
                            state.events.offerLast("{\"type\":\"close\",\"code\":1008,\"reason\":\"event queue overflow\"}");
                        }
                    });
            return token;
        } catch (Exception failure) {
            sockets.remove(token);
            throw new IllegalStateException("Spider WebSocket connection failed", failure);
        }
    }

    private static String encodeEvent(NetSocket.Event event) {
        org.json.JSONObject value = new org.json.JSONObject();
        try {
            value.put("type", event.type);
            if ("open".equals(event.type) || "close".equals(event.type) || "retry".equals(event.type))
                value.put("code", event.code);
            if (event.reason != null) value.put("reason", event.reason);
            if (event.error != null) value.put("error", event.error);
            if ("message".equals(event.type)) {
                value.put("binary", event.binary);
                if (event.content instanceof byte[]) {
                    value.put("base64", android.util.Base64.encodeToString((byte[]) event.content, android.util.Base64.NO_WRAP));
                } else {
                    value.put("content", event.content == null ? "" : String.valueOf(event.content));
                }
            }
            return value.toString();
        } catch (Exception impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private String nextEvent(String token, int waitMs) {
        SocketState state = sockets.get(token);
        if (state == null) return null;
        try {
            String event = state.events.poll(Math.max(0, Math.min(25000, waitMs)), TimeUnit.MILLISECONDS);
            if (event != null && event.contains("\"type\":\"close\"")) {
                sockets.remove(token, state);
                state.closed = true;
            }
            return event;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    private boolean send(String token, Object value) {
        SocketState state = sockets.get(token);
        if (state == null || state.socket == null || state.closed) return false;
        if (value instanceof String) return state.socket.send((String) value);
        byte[] bytes = bytes(value);
        return state.socket.send(bytes);
    }

    private static byte[] bytes(Object value) {
        if (value instanceof byte[]) return (byte[]) value;
        if (value instanceof QuickJS.Json) {
            try {
                org.json.JSONArray array = new org.json.JSONArray(((QuickJS.Json) value).text());
                byte[] result = new byte[array.length()];
                for (int i = 0; i < result.length; i++) {
                    int item = array.getInt(i);
                    if (item < 0 || item > 255) throw new IllegalArgumentException("WebSocket byte must be 0..255");
                    result[i] = (byte) item;
                }
                return result;
            } catch (Exception failure) {
                throw new IllegalArgumentException("WebSocket binary send expects a byte array", failure);
            }
        }
        if (value instanceof java.util.List) {
            java.util.List<?> list = (java.util.List<?>) value;
            byte[] result = new byte[list.size()];
            for (int i = 0; i < result.length; i++) {
                Object item = list.get(i);
                if (!(item instanceof Number)) throw new IllegalArgumentException("WebSocket byte must be numeric");
                int number = ((Number) item).intValue();
                if (number < 0 || number > 255) throw new IllegalArgumentException("WebSocket byte must be 0..255");
                result[i] = (byte) number;
            }
            return result;
        }
        throw new IllegalArgumentException("WebSocket send expects text or Uint8Array");
    }

    private boolean closeSocket(String token, boolean cancel) {
        SocketState state = sockets.get(token);
        if (state == null || state.socket == null) return false;
        if (cancel) state.socket.cancel();
        else state.socket.close();
        return true;
    }

    private String optionsFor(String url, String raw) {
        try {
            org.json.JSONObject options = new org.json.JSONObject(
                    raw == null || raw.isEmpty() ? "{}" : raw);
            org.json.JSONObject headers = new org.json.JSONObject();
            Map<String, String> safeDefaults = VodSpiderHttpClient.headersForOrigin(
                    entryUrl, url, siteHeaders);
            for (Map.Entry<String, String> entry : safeDefaults.entrySet())
                headers.put(entry.getKey(), entry.getValue());
            org.json.JSONObject supplied = options.optJSONObject("headers");
            if (supplied != null) {
                for (java.util.Iterator<String> it = supplied.keys(); it.hasNext();) {
                    String key = it.next();
                    headers.put(key, supplied.get(key));
                }
            }
            options.put("headers", headers);
            return options.toString();
        } catch (Exception failure) {
            throw new IllegalArgumentException("Invalid Spider network options", failure);
        }
    }

    private Net net(String id) {
        ensureOpen();
        if ("root".equals(id) || id == null || id.isEmpty()) return root;
        Net value = sessions.get(id);
        if (value == null) throw new IllegalStateException("Spider Net session is closed or unknown");
        return value;
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("Spider Net bridge is closed");
    }

    private static String arg(Object[] args, int index) {
        return args != null && index < args.length && args[index] != null
                ? String.valueOf(args[index]) : "";
    }

    private static int numberArg(Object[] args, int index, int fallback) {
        return args != null && index < args.length && args[index] instanceof Number
                ? ((Number) args[index]).intValue() : fallback;
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        for (SocketState state : sockets.values()) {
            state.closed = true;
            if (state.socket != null) state.socket.cancel();
        }
        sockets.clear();
        cancelWaits("root");
        for (String token : streams.keySet()) closeStream(token);
        for (Map.Entry<String, Net> entry : sessions.entrySet()) {
            cancelWaits(entry.getKey());
            entry.getValue().close();
        }
        sessions.clear();
        root.close();
    }

    private static final class WaitState {
        final String ownerId;
        final CountDownLatch latch = new CountDownLatch(1);
        volatile ScheduledFuture<?> future;
        volatile boolean cancelled;
        WaitState(String ownerId) { this.ownerId = ownerId; }
    }

    private static final class StreamState {
        final String ownerId;
        final Net.StreamResult response;
        StreamState(String ownerId, Net.StreamResult response) {
            this.ownerId = ownerId;
            this.response = response;
        }
    }

    private static final class SocketState {
        final String ownerId;
        final LinkedBlockingDeque<String> events = new LinkedBlockingDeque<>(MAX_EVENTS);
        volatile NetSocket socket;
        volatile boolean closed;
        SocketState(String ownerId) { this.ownerId = ownerId; }
    }
}
