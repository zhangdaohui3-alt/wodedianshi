package com.wodedianshi.tv;

import android.content.Context;
import android.os.Build;
import android.util.Log;
import android.webkit.CookieManager;

import com.github.catvod.net.Net;
import com.github.catvod.net.NetOptions;
import com.github.catvod.net.NetSocket;
import com.github.catvod.utils.Local;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.net.URLEncoder;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.CookiePolicy;
import java.util.Collections;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * QuickJS-NG CatVod adapter. Uses the paired MIT-licensed QuickJS Java API
 * already restored by CI; no second JavaScript engine or native library is added.
 *
 * First compatibility slice supports remote, self-contained CatVod ES modules
 * importing helpers from "catvod", plus async net.json/net.req/net.get/net.post.
 * It deliberately rejects unresolved secondary imports rather than returning
 * fake empty catalogue data.
 */
public final class VodSpiderQuickJsRuntime implements VodSpiderRuntime {
    private static final String QUICK_JS_CLASS = "com.fongmi.quickjs.QuickJS";
    private static final int MAX_SCRIPT_BYTES = 2 * 1024 * 1024;
    private static final ExecutorService IO = Executors.newCachedThreadPool(task -> {
        Thread thread = new Thread(task, "MyTV QuickJS Spider I/O");
        thread.setDaemon(true);
        return thread;
    });
    private static final ScheduledExecutorService DANMAKU_POLLERS = Executors.newScheduledThreadPool(2, task -> {
        Thread thread = new Thread(task, "MyTV QuickJS danmaku bridge");
        thread.setDaemon(true);
        return thread;
    });
    private static final ExecutorService SOCKET_CALLBACKS = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "MyTV QuickJS WebSocket callbacks");
        thread.setDaemon(true);
        return thread;
    });

    private final Object engine;
    private final VodSpiderSiteConfig site;
    private final Net net;
    private final Local local;
    private final Map<String, Net> sessions = new ConcurrentHashMap<>();
    private final Map<String, NetSocket> socketHandles = new ConcurrentHashMap<>();
    private final Set<AutoCloseable> danmakuSubscriptions = Collections.newSetFromMap(new ConcurrentHashMap<AutoCloseable, Boolean>());
    private final Map<String, String> moduleSources = new ConcurrentHashMap<>();
    private final AtomicLong moduleSourceBytes = new AtomicLong();
    private static final int MAX_MODULE_COUNT = 64;
    private static final int MAX_MODULE_BYTES = 1024 * 1024;
    private static final long MAX_TOTAL_MODULE_BYTES = 4L * 1024 * 1024;
    private final AtomicLong sessionIds = new AtomicLong();
    private final AtomicLong streamIds = new AtomicLong();
    private final Map<String, StreamHandle> streams = new ConcurrentHashMap<>();
    private static final class PendingStreamOpen {
        final String ownerSession;
        final String ownerGenerator;
        PendingStreamOpen(String ownerSession, String ownerGenerator) {
            this.ownerSession = ownerSession;
            this.ownerGenerator = ownerGenerator;
        }
    }
    private final Map<Future<Net.StreamResult>, PendingStreamOpen> pendingStreamOpens =
            new ConcurrentHashMap<>();
    // Serializes stream registration/publication with owner teardown. Without this
    // gate, closeSession/closeGenerator can run just before a pending open is added,
    // miss it, and let an abandoned response publish after its owner has closed.
    private final Object streamLifecycleLock = new Object();
    private final Set<String> closedSessionOwners =
            Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private final Set<String> closedGeneratorOwners =
            Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private boolean streamLifecycleClosed;
    private String localProxyUrl;
    private volatile boolean closed;

    public static VodSpiderQuickJsRuntime open(Context context, VodSpiderSiteConfig site) throws Exception {
        return new VodSpiderQuickJsRuntime(context, site);
    }

    private VodSpiderQuickJsRuntime(Context context, VodSpiderSiteConfig site) throws Exception {
        if (context == null || site == null) throw new IllegalArgumentException("QuickJS context and site are required");
        this.site = site;
        if (Build.VERSION.SDK_INT < 24)
            throw new IllegalStateException("QuickJS-NG Spider 需要 Android 7.0/API 24 或更高版本");
        com.github.catvod.Runtime.setContext(context.getApplicationContext());
        URI apiReference = URI.create(site.api.trim());
        if (!apiReference.isAbsolute() || apiReference.getHost() == null)
            throw new IllegalArgumentException("相对 QuickJS api 缺少配置文件基准 URL，暂不能解析");
        URI api = VodSpiderHttpClient.validateHttpUrl(site.api);
        VodSpiderHttpClient.Response downloaded = VodSpiderHttpClient.getFollowingRedirects(
                api.toString(), site.headers, Math.min(15, Math.max(1, site.timeoutSeconds)) * 1000,
                MAX_SCRIPT_BYTES);
        if (downloaded.statusCode != 200) throw new java.io.IOException("QuickJS Spider 下载失败，HTTP " + downloaded.statusCode);
        String source = downloaded.bodyUtf8();
        if (source.trim().isEmpty()) throw new java.io.IOException("QuickJS Spider 脚本为空");

        this.net = new Net(new Net.Cookies() {
            @Override public String getCookie(String url) {
                try { String value = CookieManager.getInstance().getCookie(url); return value == null ? "" : value; }
                catch (RuntimeException unavailable) { return ""; }
            }
            @Override public boolean setCookie(String url, String cookie) {
                try {
                    CookieManager manager = CookieManager.getInstance();
                    manager.setCookie(url, cookie);
                    manager.flush();
                    return true;
                } catch (RuntimeException unavailable) { return false; }
            }
        }, site.key);
        this.local = new Local(site.key);

        Object createdEngine = null;
        try {
            Class<?> type = Class.forName(QUICK_JS_CLASS);
            createdEngine = type.getConstructor().newInstance();
            this.engine = createdEngine;
            installModuleLoader(type, api);
            bindHost(type);
            localProxyUrl = VodSpiderJavaRuntime.registerExternalProxy(site.key, site.headers,
                    requestParams -> proxyResponse(requestParams));
            String transformed = transformSource(source);
            evaluateModule("globalThis.__mytvExt=" + JSONObject.quote(site.ext == null ? "" : site.ext) + ";"
                    + "globalThis.__mytvSiteKey=" + JSONObject.quote(site.key) + ";"
                    + "globalThis.__mytvDefaultHeaders=" + new JSONObject(site.headers).toString() + ";"
                    + "globalThis.__mytvUserAgent=" + JSONObject.quote(net.getUserAgent()) + ";\\n"
                    + prelude() + "\n" + transformed, Math.min(15000, site.timeoutSeconds * 1000L), api.toString());
            evaluate("if(typeof globalThis.__MyTVSpiderClass!=='function')throw new Error('脚本必须 default export 一个 Spider 子类');"
                    + "globalThis.__mytvSpider=new globalThis.__MyTVSpiderClass();"
                    + bindSpiderMethodsSource()
                    + "globalThis.__mytvCall=async function(name,argsJson){var args=JSON.parse(argsJson);"
                    + "if(name==='__mytvGeneratorRead'){var id=String(args[0]),g=__mytvGenerators.get(id);if(!g)return JSON.stringify({eof:true});"
                    + "__mytvActiveGeneratorId=id;try{var step=await g.next();if(step.done){__mytvGenerators.delete(id);__mytvGeneratorOwners.delete(id);return JSON.stringify({eof:true});}"
                    + "var chunk=step.value,bytes;if(chunk instanceof ArrayBuffer)bytes=new Uint8Array(chunk);"
                    + "else if(ArrayBuffer.isView(chunk))bytes=new Uint8Array(chunk.buffer,chunk.byteOffset,chunk.byteLength);"
                    + "else throw new TypeError('AsyncGenerator must yield ArrayBuffer or TypedArray');"
                    + "return JSON.stringify({eof:false,content:Array.from(bytes)});}finally{__mytvActiveGeneratorId=null;}}"
                    + "if(name==='__mytvGeneratorClose'){var gid=String(args[0]),iterator=__mytvGenerators.get(gid);__mytvGenerators.delete(gid);__mytvGeneratorOwners.delete(gid);"
                    + "if(iterator&&typeof iterator.return==='function')await iterator.return();return '{}';}"
                    + "if(name==='__mytvGeneratorCloseAll'){var all=Array.from(__mytvGenerators.entries());__mytvGenerators.clear();__mytvGeneratorOwners.clear();"
                    + "for(var entry of all){try{if(entry[1]&&typeof entry[1].return==='function')await entry[1].return();}catch(e){}}return '{}';}"
                    + "if(name==='__mytvStartDanmaku'){if(typeof globalThis.__mytvSpider.danmaku!=='function')return JSON.stringify('');"
                    + "var queue=[],resource=await globalThis.__mytvSpider.danmaku(String(args[0]||''),item=>{if(queue.length>=256)queue.shift();queue.push(item);});"
                    + "if(resource==null)return JSON.stringify('');var token=String(++__mytvDanmakuSequence);__mytvDanmaku.set(token,{queue,resource});return JSON.stringify(token);}"
                    + "if(name==='__mytvPollDanmaku'){var entry=__mytvDanmaku.get(String(args[0]));return JSON.stringify(entry?entry.queue.splice(0,64):[]);}"
                    + "if(name==='__mytvStopDanmaku'){var token=String(args[0]),entry=__mytvDanmaku.get(token);__mytvDanmaku.delete(token);"
                    + "if(entry&&entry.resource){if(typeof entry.resource.close==='function')await entry.resource.close();else if(typeof entry.resource==='function')await entry.resource();}return JSON.stringify({});}"
                    + "var fn=globalThis.__mytvSpider[name];if(typeof fn!=='function')return '{}';"
                    + "var value=await fn.apply(globalThis.__mytvSpider,args);if(value===undefined||value===null)value={};"
                    + "return JSON.stringify(value,function(k,v){if(v&&typeof v==='object'&&v.__mytvStreamId)return {__mytvStreamId:v.__mytvStreamId};"
                    + "if(v&&typeof v==='object'&&v.__mytvGeneratorId)return {__mytvGeneratorId:v.__mytvGeneratorId};"
                    + "if(v instanceof ArrayBuffer)return {__mytvBinary:Array.from(new Uint8Array(v))};"
                    + "if(ArrayBuffer.isView(v))return {__mytvBinary:Array.from(new Uint8Array(v.buffer,v.byteOffset,v.byteLength))};"
                    + "return typeof v==='number'&&!isFinite(v)?null:v;});};",
                    Math.min(10000, site.timeoutSeconds * 1000L), "spider-init.js");
            invoke("init", new Object[]{site.ext == null ? "" : site.ext}, Math.min(10000, site.timeoutSeconds * 1000L));
        } catch (Exception failure) {
            if (localProxyUrl != null) VodSpiderJavaRuntime.unregisterExternalProxy(site.key, localProxyUrl);
            closeFailedEngine(createdEngine);
            net.close();
            throw failure;
        } catch (LinkageError unavailableNativeRuntime) {
            if (localProxyUrl != null) VodSpiderJavaRuntime.unregisterExternalProxy(site.key, localProxyUrl);
            closeFailedEngine(createdEngine);
            net.close();
            throw new IllegalStateException("QuickJS-NG 原生运行库不可用；Java/JAR 来源仍可使用",
                    unavailableNativeRuntime);
        }
    }

    private static void closeFailedEngine(Object engine) {
        if (engine == null) return;
        try { engine.getClass().getMethod("cancelPending").invoke(engine); }
        catch (Exception ignored) { }
        try { engine.getClass().getMethod("close").invoke(engine); }
        catch (Exception ignored) { }
    }

    private void bindHost(Class<?> type) throws Exception {
        Class<?> asyncType = Class.forName(QUICK_JS_CLASS + "$AsyncFunction");
        Method bindAsync = type.getMethod("bindAsync", String.class, asyncType);
        Class<?> functionType = Class.forName(QUICK_JS_CLASS + "$Function");
        Method bind = type.getMethod("bind", String.class, functionType);
        await((Future<?>) bindAsync.invoke(engine, "__mytv_dialog", asyncFunction(args ->
                VodSpiderDialogBridge.show(stringArg(args, 0), null))), 5000);
        await((Future<?>) bindAsync.invoke(engine, "__mytv_json", asyncFunction(args -> {
            String url = stringArg(args, 0), options = stringArg(args, 1);
            return async(() -> net.json(url, options));
        })), 5000);
        await((Future<?>) bindAsync.invoke(engine, "__mytv_req", asyncFunction(args -> {
            String url = stringArg(args, 0), options = stringArg(args, 1);
            return async(() -> requestJson(url, options));
        })), 5000);
        await((Future<?>) bindAsync.invoke(engine, "__mytv_get", asyncFunction(args -> {
            String url = stringArg(args, 0), headers = stringArg(args, 1);
            return async(() -> net.get(url, headerMap(headers)));
        })), 5000);
        await((Future<?>) bindAsync.invoke(engine, "__mytv_post", asyncFunction(args -> {
            String url = stringArg(args, 0), body = stringArg(args, 1), headers = stringArg(args, 2);
            return async(() -> net.post(url, body, headerMap(headers)));
        })), 5000);
        await((Future<?>) bindAsync.invoke(engine, "__mytv_download", asyncFunction(args -> {
            String owner = stringArg(args, 0), url = stringArg(args, 1);
            String path = stringArg(args, 2), options = stringArg(args, 3);
            Net client = owner.isEmpty() ? net : requireSession(owner);
            File target = resolveDownloadTarget(com.github.catvod.Runtime.context().getCacheDir(), path);
            return async(() -> { client.download(url, options, target); return target.getAbsolutePath(); });
        })), 5000);

        await((Future<?>) bindAsync.invoke(engine, "__mytv_session_req", asyncFunction(args -> {
            Net session = requireSession(stringArg(args, 0));
            String url = stringArg(args, 1), options = stringArg(args, 2);
            return async(() -> sessionReq(session, url, options));
        })), 5000);
        await((Future<?>) bindAsync.invoke(engine, "__mytv_session_json", asyncFunction(args -> {
            Net session = requireSession(stringArg(args, 0));
            String url = stringArg(args, 1), options = stringArg(args, 2);
            return async(() -> session.json(url, options));
        })), 5000);
        await((Future<?>) bindAsync.invoke(engine, "__mytv_ws", asyncFunction(args -> {
            String url = stringArg(args, 0), options = stringArg(args, 1);
            return async(() -> net.ws(url, options));
        })), 5000);
        await((Future<?>) bindAsync.invoke(engine, "__mytv_session_ws", asyncFunction(args -> {
            Net session = requireSession(stringArg(args, 0));
            String url = stringArg(args, 1), options = stringArg(args, 2);
            return async(() -> session.ws(url, options));
        })), 5000);
        await((Future<?>) bind.invoke(engine, "__mytv_connect", syncFunction(args ->
                openSocket(net, stringArg(args, 0), stringArg(args, 1), stringArg(args, 2)))), 5000);
        await((Future<?>) bind.invoke(engine, "__mytv_session_connect", syncFunction(args ->
                openSocket(requireSession(stringArg(args, 0)), stringArg(args, 1), stringArg(args, 2), stringArg(args, 3)))), 5000);
        await((Future<?>) bind.invoke(engine, "__mytv_socket_send", syncFunction(args ->
                sendSocket(stringArg(args, 0), stringArg(args, 1), booleanArg(args, 2)))), 5000);
        await((Future<?>) bind.invoke(engine, "__mytv_socket_close", syncFunction(args -> {
            NetSocket socket = socketHandles.get(stringArg(args, 0));
            if (socket != null) socket.close();
            return socket != null;
        })), 5000);
        await((Future<?>) bind.invoke(engine, "__mytv_socket_cancel", syncFunction(args -> {
            NetSocket socket = socketHandles.get(stringArg(args, 0));
            if (socket != null) socket.cancel();
            return socket != null;
        })), 5000);
        await((Future<?>) bindAsync.invoke(engine, "__mytv_stream_open", asyncFunction(args -> {
            String owner = stringArg(args, 0), url = stringArg(args, 1), options = stringArg(args, 2);
            return async(() -> openStreamHandle(owner, url, options));
        })), 5000);
        await((Future<?>) bindAsync.invoke(engine, "__mytv_stream_read", asyncFunction(args -> {
            String id = stringArg(args, 0);
            int size = Integer.parseInt(stringArg(args, 1));
            return async(() -> readStreamHandle(id, size));
        })), 5000);
        await((Future<?>) bind.invoke(engine, "__mytv_proxy_url", syncFunction(args ->
                buildProxyUrl(stringArg(args, 0), booleanArg(args, 1)))), 5000);
        await((Future<?>) bind.invoke(engine, "__mytv_local_get", syncFunction(args -> {
            String value = local.get(stringArg(args, 0));
            return value;
        })), 5000);
        await((Future<?>) bind.invoke(engine, "__mytv_local_set", syncFunction(args -> {
            local.set(stringArg(args, 0), stringArg(args, 1));
            return true;
        })), 5000);
        await((Future<?>) bind.invoke(engine, "__mytv_local_delete", syncFunction(args -> {
            local.delete(stringArg(args, 0));
            return true;
        })), 5000);
        await((Future<?>) bind.invoke(engine, "__mytv_cookie_get", syncFunction(args ->
                net.getCookie(stringArg(args, 0)))), 5000);
        await((Future<?>) bind.invoke(engine, "__mytv_session_create", syncFunction(args -> createSession())), 5000);
        await((Future<?>) bind.invoke(engine, "__mytv_session_close", syncFunction(args -> {
            closeSession(stringArg(args, 0));
            return true;
        })), 5000);
        await((Future<?>) bind.invoke(engine, "__mytv_stream_close", syncFunction(args -> {
            closeStream(stringArg(args, 0));
            return true;
        })), 5000);
        await((Future<?>) bind.invoke(engine, "__mytv_session_cookie_get", syncFunction(args ->
                requireSession(stringArg(args, 0)).getCookie(stringArg(args, 1)))), 5000);
        await((Future<?>) bind.invoke(engine, "__mytv_session_cookie_set", syncFunction(args ->
                requireSession(stringArg(args, 0)).setCookie(stringArg(args, 1), stringArg(args, 2)))), 5000);
        await((Future<?>) bind.invoke(engine, "__mytv_cookie_set", syncFunction(args ->
                net.setCookie(stringArg(args, 0), stringArg(args, 1)))), 5000);
        await((Future<?>) bind.invoke(engine, "__mytv_html_query", syncFunction(args ->
                VodSpiderHtmlQuery.query(stringArg(args, 0), stringArg(args, 1)))), 5000);
        await((Future<?>) bind.invoke(engine, "__mytv_sha256", syncFunction(args ->
                VodSpiderCrypto.sha256X(stringArg(args, 0)))), 5000);
        await((Future<?>) bind.invoke(engine, "__mytv_md5", syncFunction(args ->
                VodSpiderCrypto.md5X(stringArg(args, 0)))), 5000);
        await((Future<?>) bind.invoke(engine, "__mytv_aes", syncFunction(args ->
                VodSpiderCrypto.aesX(stringArg(args, 0), booleanArg(args, 1),
                        stringArg(args, 2), booleanArg(args, 3), stringArg(args, 4),
                        stringArg(args, 5), booleanArg(args, 6)))), 5000);
        await((Future<?>) bind.invoke(engine, "__mytv_log", syncFunction(args -> {
            String level = stringArg(args, 0);
            StringBuilder message = new StringBuilder();
            if (args != null) for (int i = 1; i < args.length; i++) {
                if (i > 1) message.append(' ');
                message.append(String.valueOf(args[i]));
            }
            String value = message.toString();
            if ("error".equalsIgnoreCase(level)) Log.e("MyTV-QuickJS", value);
            else if ("warn".equalsIgnoreCase(level)) Log.w("MyTV-QuickJS", value);
            else if ("info".equalsIgnoreCase(level)) Log.i("MyTV-QuickJS", value);
            else Log.d("MyTV-QuickJS", value);
            return null;
        })), 5000);
    }

    private String openSocket(Net owner, String id, String url, String options) throws Exception {
        ensureOpen();
        if (id == null || id.isEmpty()) throw new IllegalArgumentException("WebSocket callback id is required");
        NetSocket socket = owner.connect(url, options,
                (handle, event) -> SOCKET_CALLBACKS.execute(() -> dispatchSocketEvent(id, event)));
        if (socketHandles.putIfAbsent(id, socket) != null) {
            socket.cancel();
            throw new IllegalStateException("Duplicate WebSocket callback id");
        }
        return id;
    }

    private boolean sendSocket(String id, String payload, boolean binary) throws Exception {
        NetSocket socket = socketHandles.get(id);
        if (socket == null) return false;
        if (!binary) return socket.send(payload);
        JSONArray values = new JSONArray(payload);
        byte[] bytes = new byte[values.length()];
        for (int i = 0; i < values.length(); i++) {
            int value = values.getInt(i);
            if (value < 0 || value > 255) throw new IllegalArgumentException("WebSocket byte out of range");
            bytes[i] = (byte) value;
        }
        return socket.send(bytes);
    }

    private void dispatchSocketEvent(String id, NetSocket.Event event) {
        try {
            JSONObject value = new JSONObject().put("type", event.type).put("code", event.code)
                    .put("binary", event.binary);
            if (event.reason != null) value.put("reason", event.reason);
            if (event.error != null) value.put("error", event.error);
            if (event.content instanceof byte[])
                value.put("content", android.util.Base64.encodeToString((byte[]) event.content, android.util.Base64.NO_WRAP));
            else if (event.content != null) value.put("content", String.valueOf(event.content));
            if (!closed) invoke("__mytvSocketEvent", new Object[]{id, value.toString()}, 5000);
        } catch (Exception ignored) {
        } finally {
            if ("close".equals(event.type)) socketHandles.remove(id);
        }
    }

    private static final class StreamHandle {
        final Net.StreamResult response;
        final String ownerSession;
        final String ownerGenerator;
        // Serialize concurrent reads without holding the response monitor: close() must
        // remain able to disconnect the upstream socket while a read is blocked.
        final Object readLock = new Object();
        StreamHandle(Net.StreamResult response, String ownerSession, String ownerGenerator) {
            this.response = response;
            this.ownerSession = ownerSession;
            this.ownerGenerator = ownerGenerator;
        }
    }

    static File resolveDownloadTarget(File cacheDirectory, String path) throws IOException {
        if (cacheDirectory == null || path == null || path.trim().isEmpty())
            throw new IllegalArgumentException("Spider download path is required");
        File relative = new File(path.trim());
        if (relative.isAbsolute()) throw new IllegalArgumentException("Spider download path must be relative to app cache");
        File root = cacheDirectory.getCanonicalFile();
        File target = new File(root, path.trim()).getCanonicalFile();
        String rootPath = root.getPath();
        if (target.equals(root) || !target.getPath().startsWith(rootPath + File.separator))
            throw new IllegalArgumentException("Spider download path escapes app cache");
        return target;
    }

    private String openStreamHandle(String owner, String url, String options) throws Exception {
        String sessionOwner = owner == null ? "" : owner;
        String generatorOwner = "";
        if (sessionOwner.startsWith("__generator:")) {
            String combined = sessionOwner.substring("__generator:".length());
            int separator = combined.indexOf(':');
            generatorOwner = separator < 0 ? combined : combined.substring(0, separator);
            sessionOwner = separator < 0 ? "" : combined.substring(separator + 1);
        }
        Future<Net.StreamResult> pending;
        PendingStreamOpen ownerInfo = new PendingStreamOpen(sessionOwner, generatorOwner);
        synchronized (streamLifecycleLock) {
            ensureOpen();
            if (isStreamOwnerClosed(sessionOwner, generatorOwner,
                    closedSessionOwners, closedGeneratorOwners, streamLifecycleClosed))
                throw new java.util.concurrent.CancellationException("QuickJS stream owner already closed");
            Net client = sessionOwner.isEmpty() ? net : requireSession(sessionOwner);
            pending = client.requestStreamAsync(url, NetOptions.from(options));
            pendingStreamOpens.put(pending, ownerInfo);
        }

        Net.StreamResult response;
        String id;
        try {
            response = (Net.StreamResult) await(pending, 30000);
            synchronized (streamLifecycleLock) {
                // Registration, owner teardown and publication share one lock. A
                // teardown either cancels this pending future or prevents publication.
                if (!pendingStreamOpens.containsKey(pending)
                        || isStreamOwnerClosed(sessionOwner, generatorOwner,
                        closedSessionOwners, closedGeneratorOwners, streamLifecycleClosed)) {
                    pendingStreamOpens.remove(pending);
                    try { response.close(); } catch (Exception ignored) { }
                    throw new java.util.concurrent.CancellationException("QuickJS stream owner closed");
                }
                pendingStreamOpens.remove(pending);
                id = Long.toString(streamIds.incrementAndGet());
                streams.put(id, new StreamHandle(response, sessionOwner, generatorOwner));
            }
        } finally {
            synchronized (streamLifecycleLock) { pendingStreamOpens.remove(pending); }
        }

        JSONObject result = new JSONObject();
        result.put("id", id);
        result.put("code", response.code);
        result.put("contentType", response.contentType == null ? "" : response.contentType);
        JSONObject headers = new JSONObject();
        if (response.headers != null) for (Map.Entry<String, String> entry : response.headers.entrySet()) {
            String value = entry.getValue();
            headers.put(entry.getKey(), value == null ? "" : value);
        }
        result.put("headers", headers);
        return result.toString();
    }

    private String readStreamHandle(String id, int size) throws Exception {
        if (size < 1 || size > 1048576) throw new IllegalArgumentException("stream read size must be 1..1048576");
        StreamHandle handle = streams.get(id);
        if (handle == null) throw new IllegalStateException("QuickJS stream 已关闭或不存在");
        byte[] buffer = new byte[size];
        int count;
        synchronized (handle.readLock) { count = handle.response.read(buffer); }
        if (count < 0) return new JSONObject().put("eof", true).toString();
        byte[] chunk = count == buffer.length ? buffer : Arrays.copyOf(buffer, count);
        return new JSONObject().put("eof", false)
                .put("content", android.util.Base64.encodeToString(chunk, android.util.Base64.NO_WRAP)).toString();
    }

    private void closeStream(String id) {
        StreamHandle handle = streams.remove(id);
        if (handle != null) {
            try { handle.response.close(); } catch (Exception ignored) { }
        }
    }

    static boolean belongsToSession(String ownerSession, String sessionId) {
        return sessionId != null && sessionId.equals(ownerSession);
    }

    static boolean isStreamOwnerClosed(String ownerSession, String ownerGenerator,
                                       Set<String> closedSessions, Set<String> closedGenerators,
                                       boolean shuttingDown) {
        return shuttingDown
                || ownerSession != null && !ownerSession.isEmpty() && closedSessions.contains(ownerSession)
                || ownerGenerator != null && !ownerGenerator.isEmpty() && closedGenerators.contains(ownerGenerator);
    }

    static boolean belongsToPendingStreamOwner(String ownerSession, String ownerGenerator,
                                               String sessionId, String generatorId) {
        return (sessionId == null || belongsToSession(ownerSession, sessionId))
                && (generatorId == null || belongsToGenerator(ownerGenerator, generatorId));
    }

    private void closeStreamsForSession(String sessionId) {
        synchronized (streamLifecycleLock) {
            closedSessionOwners.add(sessionId);
            cancelPendingStreamOpensLocked(sessionId, null);
            for (Map.Entry<String, StreamHandle> entry : streams.entrySet()) {
                if (belongsToSession(entry.getValue().ownerSession, sessionId)) closeStream(entry.getKey());
            }
        }
    }

    private void closeAllStreams() {
        synchronized (streamLifecycleLock) {
            streamLifecycleClosed = true;
            cancelPendingStreamOpensLocked(null, null);
            for (String id : new java.util.ArrayList<>(streams.keySet())) closeStream(id);
        }
    }

    private void cancelPendingStreamOpensLocked(String sessionId, String generatorId) {
        for (Map.Entry<Future<Net.StreamResult>, PendingStreamOpen> entry : pendingStreamOpens.entrySet()) {
            PendingStreamOpen owner = entry.getValue();
            if (belongsToPendingStreamOwner(owner.ownerSession, owner.ownerGenerator,
                    sessionId, generatorId)
                    && pendingStreamOpens.remove(entry.getKey(), owner)) {
                entry.getKey().cancel(true);
            }
        }
    }

    private Net requireSession(String id) {
        ensureOpen();
        Net value = sessions.get(id);
        if (value == null) throw new IllegalStateException("QuickJS Session 已关闭或不存在");
        return value;
    }

    private String createSession() {
        ensureOpen();
        String id = Long.toString(sessionIds.incrementAndGet());
        sessions.put(id, new Net(new SessionCookies(), site.key + ":session:" + id));
        return id;
    }

    private void closeSession(String id) {
        closeStreamsForSession(id);
        Net value = sessions.remove(id);
        if (value != null) value.close();
    }

    private static Object sessionReq(Net session, String url, String options) throws Exception {
        Object[] parts = session.reqParts(url, options);
        JSONObject result = new JSONObject(String.valueOf(parts[0]));
        Object content = parts.length > 1 ? parts[1] : "";
        if (content instanceof byte[]) {
            content = android.util.Base64.encodeToString((byte[]) content, android.util.Base64.NO_WRAP);
            result.put("encoding", "base64");
        }
        result.put("content", content == null ? "" : content);
        return result.toString();
    }

    private static final class SessionCookies implements Net.Cookies {
        private final java.net.CookieManager manager = new java.net.CookieManager(null, CookiePolicy.ACCEPT_ALL);
        @Override public synchronized String getCookie(String url) {
            try {
                List<String> values = manager.get(URI.create(url), Collections.emptyMap()).get("Cookie");
                return values == null || values.isEmpty() ? "" : String.join("; ", values);
            } catch (Exception ignored) { return ""; }
        }
        @Override public synchronized boolean setCookie(String url, String cookie) {
            try {
                Map<String, List<String>> headers = new HashMap<>();
                headers.put("Set-Cookie", Collections.singletonList(cookie));
                manager.put(URI.create(url), headers);
                return true;
            } catch (Exception ignored) { return false; }
        }
    }

    private static CompletableFuture<Object> async(java.util.concurrent.Callable<Object> task) {
        return CompletableFuture.supplyAsync(() -> {
            try { return task.call(); }
            catch (Exception failure) { throw new java.util.concurrent.CompletionException(failure); }
        }, IO);
    }

    private interface HostCall { Object call(Object[] args) throws Exception; }

    private Object asyncFunction(HostCall call) throws Exception {
        Class<?> contract = Class.forName(QUICK_JS_CLASS + "$AsyncFunction");
        InvocationHandler handler = (proxy, method, args) -> {
            if ("call".equals(method.getName())) {
                Object[] values = args != null && args.length == 1 && args[0] instanceof Object[]
                        ? (Object[]) args[0] : new Object[0];
                Object result = call.call(values);
                if (result instanceof CompletableFuture) return result;
                return CompletableFuture.completedFuture(result);
            }
            if ("toString".equals(method.getName())) return "MyTVQuickJSSpiderHost";
            return null;
        };
        return Proxy.newProxyInstance(contract.getClassLoader(), new Class<?>[]{contract}, handler);
    }

    private Object syncFunction(HostCall call) throws Exception {
        Class<?> contract = Class.forName(QUICK_JS_CLASS + "$Function");
        InvocationHandler handler = (proxy, method, args) -> {
            if ("call".equals(method.getName())) {
                Object[] values = args != null && args.length == 1 && args[0] instanceof Object[]
                        ? (Object[]) args[0] : new Object[0];
                return call.call(values);
            }
            if ("toString".equals(method.getName())) return "MyTVQuickJSSpiderHost";
            return null;
        };
        return Proxy.newProxyInstance(contract.getClassLoader(), new Class<?>[]{contract}, handler);
    }


    private static Map<String, String> headerMap(String json) throws Exception {
        JSONObject object = json == null || json.trim().isEmpty() ? new JSONObject() : new JSONObject(json);
        java.util.LinkedHashMap<String, String> headers = new java.util.LinkedHashMap<>();
        for (java.util.Iterator<String> keys = object.keys(); keys.hasNext();) {
            String key = keys.next();
            Object value = object.opt(key);
            if (value != null && value != JSONObject.NULL) headers.put(key, String.valueOf(value));
        }
        return headers;
    }

    private String requestJson(String url, String options) {
        try {
            // CatVod buffer=3 returns raw bytes; bridge them as Base64 and decode to ArrayBuffer in QuickJS.
            Object[] parts = net.reqParts(url, options);
            JSONObject result = new JSONObject(String.valueOf(parts[0]));
            Object content = parts.length > 1 ? parts[1] : "";
            if (content instanceof byte[]) {
                content = android.util.Base64.encodeToString((byte[]) content, android.util.Base64.NO_WRAP);
                result.put("encoding", "base64");
            }
            result.put("content", content == null ? "" : content);
            return result.toString();
        } catch (Exception failure) {
            try { return new JSONObject().put("code", 0).put("headers", new JSONObject())
                    .put("error", failure.getMessage() == null ? "request failed" : failure.getMessage())
                    .put("content", "").toString(); }
            catch (Exception impossible) { throw new IllegalStateException(impossible); }
        }
    }


    private void installModuleLoader(Class<?> quickJsType, URI rootApi) throws Exception {
        Class<?> loaderType = Class.forName(QUICK_JS_CLASS + "$ModuleLoader");
        Object loader = Proxy.newProxyInstance(loaderType.getClassLoader(),
                new Class<?>[]{loaderType}, (proxy, method, args) -> {
                    String name = args != null && args.length > 0 ? String.valueOf(args[args.length - 1]) : "";
                    if ("normalize".equals(method.getName())) {
                        String base = args == null || args.length < 2 ? rootApi.toString() : String.valueOf(args[0]);
                        return resolveModuleName(base, name);
                    }
                    if ("load".equals(method.getName())) return loadModuleSource(name, rootApi);
                    if ("url".equals(method.getName())) return name;
                    if ("toString".equals(method.getName())) return "MyTV CatVod QuickJS module loader";
                    if ("hashCode".equals(method.getName())) return System.identityHashCode(proxy);
                    if ("equals".equals(method.getName())) return proxy == (args == null ? null : args[0]);
                    throw new UnsupportedOperationException("Unsupported QuickJS module loader method: " + method.getName());
                });
        Method setter = quickJsType.getMethod("setModuleLoader", loaderType);
        await((Future<?>) setter.invoke(engine, loader), 5000);
    }

    static String resolveModuleName(String base, String specifier) {
        if (specifier == null || specifier.trim().isEmpty())
            throw new IllegalArgumentException("QuickJS 模块路径为空");
        String value = specifier.trim();
        URI requested = URI.create(value);
        if (!requested.isAbsolute() && !(value.startsWith("./") || value.startsWith("../") || value.startsWith("/")))
            throw new IllegalArgumentException("不支持未声明的裸模块依赖: " + value);
        URI parent = URI.create(base);
        URI resolved = (requested.isAbsolute() ? requested : parent.resolve(requested)).normalize();
        String scheme = resolved.getScheme();
        if (!("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                || resolved.getHost() == null || resolved.getUserInfo() != null)
            throw new IllegalArgumentException("QuickJS 模块只允许 HTTP(S) URL: " + value);
        return resolved.toString();
    }

    private String loadModuleSource(String moduleUrl, URI rootApi) throws Exception {
        String cached = moduleSources.get(moduleUrl);
        if (cached != null) return cached;
        synchronized (moduleSources) {
            cached = moduleSources.get(moduleUrl);
            if (cached != null) return cached;
            if (moduleSources.size() >= MAX_MODULE_COUNT)
                throw new IllegalStateException("QuickJS Spider 模块数量超过限制");
            Map<String, String> headers = new java.util.LinkedHashMap<>();
            boolean sameOrigin = sameOrigin(rootApi, URI.create(moduleUrl));
            if (site.headers != null) {
                for (Map.Entry<String, String> entry : site.headers.entrySet()) {
                    String key = entry.getKey();
                    if (key == null || entry.getValue() == null) continue;
                    if (sameOrigin || "User-Agent".equalsIgnoreCase(key)
                            || "Accept".equalsIgnoreCase(key)
                            || "Accept-Language".equalsIgnoreCase(key)) {
                        headers.put(key, entry.getValue());
                    }
                }
            }
            if (!containsHeader(headers, "Accept"))
                headers.put("Accept", "application/javascript, text/javascript, */*;q=0.8");
            VodSpiderHttpClient.Response response = VodSpiderHttpClient.getFollowingRedirects(
                    moduleUrl, headers, Math.min(15, Math.max(1, site.timeoutSeconds)) * 1000,
                    MAX_MODULE_BYTES);
            if (response.statusCode != 200)
                throw new java.io.IOException("QuickJS 依赖模块下载失败，HTTP "
                        + response.statusCode + ": " + moduleUrl);
            String source = response.bodyUtf8();
            if (source.trim().isEmpty())
                throw new java.io.IOException("QuickJS 依赖模块为空: " + moduleUrl);
            int bytes = source.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
            long total = moduleSourceBytes.addAndGet(bytes);
            if (total > MAX_TOTAL_MODULE_BYTES) {
                moduleSourceBytes.addAndGet(-bytes);
                throw new IllegalStateException("QuickJS Spider 依赖总大小超过 4 MiB");
            }
            moduleSources.put(moduleUrl, source);
            return source;
        }
    }

    private static boolean sameOrigin(URI left, URI right) {
        return left != null && right != null
                && left.getScheme() != null && left.getScheme().equalsIgnoreCase(right.getScheme())
                && left.getHost() != null && left.getHost().equalsIgnoreCase(right.getHost())
                && effectivePort(left) == effectivePort(right);
    }

    private static int effectivePort(URI uri) {
        if (uri.getPort() >= 0) return uri.getPort();
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    private static boolean containsHeader(Map<String, String> headers, String name) {
        for (String key : headers.keySet()) if (name.equalsIgnoreCase(key)) return true;
        return false;
    }


    private void evaluateModule(String source, long timeout, String name) throws Exception {
        ensureOpen();
        Method method = engine.getClass().getMethod("evaluateModule", String.class, String.class);
        Object future = method.invoke(engine, source, name);
        await((Future<?>) future, Math.max(2000L, timeout + 1500L));
    }

    private void evaluate(String source, long timeout, String name) throws Exception {
        ensureOpen();
        Method method = engine.getClass().getMethod("evaluateTimed", long.class, String.class, String.class);
        Object future = method.invoke(engine, Math.max(1000L, timeout), source, name);
        await((Future<?>) future, Math.max(2000L, timeout + 1500L));
    }

    private synchronized String invoke(String method, Object[] args, long timeout) throws Exception {
        ensureOpen();
        String argsJson = new JSONArray(args == null ? new Object[0] : args).toString();
        String script = "globalThis.__mytvCall(" + JSONObject.quote(method) + "," + JSONObject.quote(argsJson) + ")";
        Method evaluate = engine.getClass().getMethod("evaluateTimed", long.class, String.class, String.class);
        Object future = evaluate.invoke(engine, Math.max(1000L, timeout), script, "spider-call-" + method);
        Object result = await((Future<?>) future, Math.max(2000L, timeout + 1500L));
        return result == null ? "{}" : String.valueOf(result);
    }

    private static Object await(Future<?> future, long timeoutMs) throws Exception {
        try { return future.get(timeoutMs, TimeUnit.MILLISECONDS); }
        catch (ExecutionException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            throw new IllegalStateException(cause);
        } catch (java.util.concurrent.TimeoutException timeout) {
            future.cancel(false);
            throw timeout;
        } catch (InterruptedException interrupted) {
            future.cancel(false);
            Thread.currentThread().interrupt();
            throw interrupted;
        }
    }

    private static String replaceCatVodImports(String source) {
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile(
                "(?m)^\\s*import\\s*\\{([^}]*)}\\s*from\\s+['\"]catvod['\"]\\s*;?");
        java.util.regex.Matcher matcher = pattern.matcher(source);
        StringBuffer output = new StringBuffer();
        java.util.Set<String> supported = new java.util.HashSet<>(java.util.Arrays.asList(
                "Spider", "net", "local", "js", "htmlQuery", "proxyUrl", "link", "page",
                "aesX", "md5X", "sha256X", "randomX", "dialog"));
        while (matcher.find()) {
            StringBuilder bindings = new StringBuilder();
            for (String raw : matcher.group(1).split(",")) {
                String token = raw.trim();
                if (token.isEmpty()) continue;
                String[] alias = token.split("\\s+as\\s+", 2);
                String imported = alias[0].trim();
                String localName = alias.length > 1 ? alias[1].trim() : imported;
                if (!supported.contains(imported)
                        || !localName.matches("[A-Za-z_$][A-Za-z0-9_$]*")) {
                    throw new IllegalArgumentException("当前 QuickJS Spider 尚不支持 catvod 导入项: " + token);
                }
                if (bindings.length() > 0) bindings.append(',');
                bindings.append(imported);
                if (!imported.equals(localName)) bindings.append(':').append(localName);
            }
            matcher.appendReplacement(output, java.util.regex.Matcher.quoteReplacement(
                    "const {" + bindings + "}=globalThis.__mytvCatVod;"));
        }
        matcher.appendTail(output);
        return output.toString();
    }

    static String transformSource(String source) {
        if (source == null || source.trim().isEmpty()) throw new IllegalArgumentException("QuickJS Spider source is empty");
        String normalized = source.startsWith("\uFEFF") ? source.substring(1) : source;
        String transformed = replaceCatVodImports(normalized);
        // External static imports are resolved by the native QuickJS ModuleLoader.
        // Bare package names remain unsupported because this runtime has no Node package resolver.
        transformed = transformed.replaceFirst("\\bexport\\s+default\\s+class\\b",
                "globalThis.__MyTVSpiderClass = class");
        if (!transformed.contains("__MyTVSpiderClass"))
            throw new IllegalArgumentException("QuickJS Spider 必须使用 export default class");
        return transformed;
    }

    /** Mirrors CatVod QuickJS: prototype methods are bound to the Spider instance. */
    static String bindSpiderMethodsSource() {
        return "var __mytvBindTarget=globalThis.__mytvSpider;"
                + "for(var __mytvProto=Object.getPrototypeOf(__mytvBindTarget);__mytvProto&&__mytvProto!==Object.prototype;__mytvProto=Object.getPrototypeOf(__mytvProto)){"
                + "var __mytvNames=Object.getOwnPropertyNames(__mytvProto);"
                + "for(var __mytvIndex=0;__mytvIndex<__mytvNames.length;__mytvIndex++){var __mytvName=__mytvNames[__mytvIndex];"
                + "if(__mytvName==='constructor'||Object.prototype.hasOwnProperty.call(__mytvBindTarget,__mytvName))continue;"
                + "var __mytvMethod=Object.getOwnPropertyDescriptor(__mytvProto,__mytvName);"
                + "if(__mytvMethod&&typeof __mytvMethod.value==='function')Object.defineProperty(__mytvBindTarget,__mytvName,"
                + "{value:__mytvMethod.value.bind(__mytvBindTarget),writable:true,configurable:true,enumerable:!!__mytvMethod.enumerable});}}";
    }

    static String prelude() {
        return "const __mytvNet={"
                + "options:o=>Object.assign({},o||{},{headers:Object.assign({},globalThis.__mytvDefaultHeaders,(o&&o.headers)||{})}),"
                + "json:async(u,o={})=>JSON.parse(await __mytv_json(u,JSON.stringify(__mytvNet.options(o)))),"
                + "ws:async(u,o={})=>JSON.parse(await __mytv_ws(u,JSON.stringify(__mytvNet.options(o)))),connect:(u,o,cb)=>__mytvConnect('',u,o,cb),"
                + "req:async(u,o={})=>{const r=JSON.parse(await __mytv_req(u,JSON.stringify(__mytvNet.options(o))));if(r.encoding==='base64'){const s=r.content||'',a='ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';const pad=s.endsWith('==')?2:s.endsWith('=')?1:0;const out=new Uint8Array((s.length*3>>2)-pad);let acc=0,bits=0,pos=0;for(let i=0;i<s.length;i++){const c=s.charAt(i);if(c==='=')break;const v=a.indexOf(c);if(v<0)continue;acc=(acc<<6)|v;bits+=6;if(bits>=8){bits-=8;out[pos++]=(acc>>bits)&255;}}r.content=out.buffer;}return r;},"
                + "openStream:(u,o={})=>__mytvOpenStream('',u,o),"
                + "stream:async(u,o={})=>__mytvStream('',u,o),"
                + "get:async(u,h={})=>await __mytv_get(u,JSON.stringify(Object.assign({},globalThis.__mytvDefaultHeaders,h||{}))),"
                + "post:async(u,b,h={})=>await __mytv_post(u,b,JSON.stringify(Object.assign({},globalThis.__mytvDefaultHeaders,h||{}))),"
                + "download:async(u,path,o={})=>__mytv_download('',u,path,JSON.stringify(__mytvNet.options(o))),"
                + "getCookie:u=>__mytv_cookie_get(u),setCookie:(u,c)=>__mytv_cookie_set(u,c),"
                + "getUserAgent:()=>globalThis.__mytvUserAgent};"
                + "let __mytvSocketSequence=0;const __mytvSocketCallbacks=new Map();"
                 + "const __mytvConnect=(owner,u,o,callback)=>{if(typeof callback!=='function')throw new TypeError('net.connect requires a callback');"
                 + "const id=String(++__mytvSocketSequence);if(owner)__mytv_session_connect(owner,id,u,JSON.stringify(__mytvNet.options(o)));else __mytv_connect(id,u,JSON.stringify(__mytvNet.options(o)));"
                 + "const socket={send:data=>{if(typeof data==='string')return __mytv_socket_send(id,data,false);"
                 + "const bytes=data instanceof ArrayBuffer?new Uint8Array(data):ArrayBuffer.isView(data)?new Uint8Array(data.buffer,data.byteOffset,data.byteLength):null;"
                 + "if(!bytes)throw new TypeError('WebSocket send expects text or binary data');return __mytv_socket_send(id,JSON.stringify(Array.from(bytes)),true);},"
                 + "close:()=>__mytv_socket_close(id),cancel:()=>__mytv_socket_cancel(id)};__mytvSocketCallbacks.set(id,{callback,socket});return socket;};"
                 + "globalThis.__mytvSocketEvent=(id,json)=>{const entry=__mytvSocketCallbacks.get(String(id));if(!entry)return;const event=JSON.parse(json);"
                 + "if(event.binary)event.content=__mytvDecodeBinary(event.content||'');try{entry.callback(entry.socket,event);}finally{if(event.type==='close')__mytvSocketCallbacks.delete(String(id));}};"
                 + "const __mytvDecodeBinary=s=>{const a='ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';const pad=s.endsWith('==')?2:s.endsWith('=')?1:0;"
                + "const out=new Uint8Array((s.length*3>>2)-pad);let acc=0,bits=0,pos=0;for(let i=0;i<s.length;i++){const c=s.charAt(i);if(c==='=')break;const v=a.indexOf(c);if(v<0)continue;acc=(acc<<6)|v;bits+=6;if(bits>=8){bits-=8;out[pos++]=(acc>>bits)&255;}}return out.buffer;};"
                + "let __mytvActiveGeneratorId=null;const __mytvGenerators=new Map(),__mytvGeneratorOwners=new Map();let __mytvGeneratorSequence=0;"
                + "const __mytvDanmaku=new Map();let __mytvDanmakuSequence=0;"
                + "const __mytvOpenStream=async(owner,u,o={})=>{if(__mytvActiveGeneratorId)owner='__generator:'+__mytvActiveGeneratorId+(owner?':'+owner:'');"
                + "const r=JSON.parse(await __mytv_stream_open(owner,u,JSON.stringify(__mytvNet.options(o))));let closed=false;"
                + "return {__mytvStreamId:r.id,code:r.code,headers:r.headers||{},contentType:r.contentType||'',read:async(size=65536)=>{if(closed)return null;"
                + "const v=JSON.parse(await __mytv_stream_read(r.id,size));if(v.eof){closed=true;__mytv_stream_close(r.id);return null;}return __mytvDecodeBinary(v.content||'');},"
                + "close:()=>{if(!closed){closed=true;__mytv_stream_close(r.id);}}};};"
                + "const __mytvStream=async(owner,input,o={})=>{if(typeof input==='string'){const r=await __mytvOpenStream(owner,input,o);return {code:r.code,contentType:r.contentType,stream:r,headers:r.headers};}"
                + "if(input&&typeof input[Symbol.asyncIterator]==='function'){const id=String(++__mytvGeneratorSequence);__mytvGenerators.set(id,input[Symbol.asyncIterator]());if(owner)__mytvGeneratorOwners.set(id,owner);"
                + "return {code:200,contentType:'application/octet-stream',stream:{__mytvGeneratorId:id},headers:{}};}"
                + "throw new TypeError('net.stream expects an HTTP URL or AsyncGenerator');};"
                + "const __mytvGeneratorCloseSession=async sid=>{const owned=[];for(const pair of __mytvGeneratorOwners.entries())if(pair[1]===sid)owned.push(pair[0]);for(const gid of owned){const iterator=__mytvGenerators.get(gid);__mytvGenerators.delete(gid);__mytvGeneratorOwners.delete(gid);try{if(iterator&&typeof iterator.return==='function')await iterator.return();}catch(e){}}};"
                + "const __mytvCache=new Map(),__mytvLoads=new Map(),__mytvEpoch=new Map(),__mytvPersistentPrefix='__mytv_net_cache_v1:';"
                + "const __mytvPersistentRead=k=>{try{const v=__mytvLocal.get(__mytvPersistentPrefix+k);return v&&Number.isSafeInteger(v.expires)&&Object.prototype.hasOwnProperty.call(v,'value')?v:null;}catch(e){__mytvLocal.delete(__mytvPersistentPrefix+k);return null;}};"
                + "const __mytvPersistentWrite=(k,v,ttl)=>{__mytvLocal.set(__mytvPersistentPrefix+k,{expires:Date.now()+ttl,value:__mytvClone(v)});let keys=__mytvLocal.get(__mytvPersistentPrefix+'__keys')||[];if(!Array.isArray(keys))keys=[];if(!keys.includes(k)){keys.push(k);if(keys.length>256){const expired=keys.shift();__mytvLocal.delete(__mytvPersistentPrefix+expired);}__mytvLocal.set(__mytvPersistentPrefix+'__keys',keys);}};"
                + "const __mytvPersistentDelete=k=>{__mytvLocal.delete(__mytvPersistentPrefix+k);let keys=__mytvLocal.get(__mytvPersistentPrefix+'__keys')||[];if(Array.isArray(keys)){keys=keys.filter(v=>v!==k);__mytvLocal.set(__mytvPersistentPrefix+'__keys',keys);}};"
                + "const __mytvClone=value=>value==null?value:JSON.parse(JSON.stringify(value));"
                + "const __mytvLoad=(k,o,loader)=>{if(__mytvLoads.has(k))return __mytvLoads.get(k);const epoch=__mytvEpoch.get(k)||0;let task=Promise.resolve().then(loader).then(value=>{if((__mytvEpoch.get(k)||0)===epoch){__mytvCache.set(k,{value:__mytvClone(value),expires:Date.now()+o.ttl});if(o.persist)__mytvPersistentWrite(k,value,o.ttl);}return value;});__mytvLoads.set(k,task);task.finally(()=>{if(__mytvLoads.get(k)===task)__mytvLoads.delete(k);}).catch(()=>{});return task;};"
                + "__mytvNet.cached=async(k,o,loader)=>{if(!o||!Number.isSafeInteger(o.ttl)||o.ttl<0)throw new TypeError('cached requires a nonnegative integer ttl');if(typeof k!=='string'||!k||k.length>512)throw new TypeError('cached requires a nonempty key of at most 512 characters');const persisted=o.persist?__mytvPersistentRead(k):null;if(persisted&&persisted.expires>Date.now())return __mytvClone(persisted.value);const hit=__mytvCache.get(k);if(hit&&hit.expires>Date.now())return __mytvClone(hit.value);const stale=persisted||hit;if(stale&&o.stale!==false){__mytvNet.refresh(k,o,loader);return __mytvClone(stale.value);}return __mytvClone(await __mytvLoad(k,o,loader));};"
                + "__mytvNet.peek=k=>{if(typeof k!=='string'||!k)return null;const hit=__mytvCache.get(k);if(hit)return __mytvClone(hit.value);const persisted=__mytvPersistentRead(k);return persisted?__mytvClone(persisted.value):null};"
                + "__mytvNet.refresh=(k,o,loader)=>{if(!o||!Number.isSafeInteger(o.ttl)||o.ttl<0)throw new TypeError('refresh requires a nonnegative integer ttl');if(typeof k!=='string'||!k||k.length>512)throw new TypeError('refresh requires a nonempty key of at most 512 characters');__mytvLoad(k,o,loader).catch(()=>{});};"
                + "__mytvNet.clearCache=k=>{if(k===undefined){const keys=new Set([...__mytvCache.keys(),...__mytvLoads.keys()]);for(const key of keys)__mytvEpoch.set(key,(__mytvEpoch.get(key)||0)+1);__mytvCache.clear();__mytvLoads.clear();const persisted=__mytvLocal.get(__mytvPersistentPrefix+'__keys')||[];if(Array.isArray(persisted))for(const key of persisted)__mytvLocal.delete(__mytvPersistentPrefix+key);__mytvLocal.delete(__mytvPersistentPrefix+'__keys');}else{__mytvEpoch.set(k,(__mytvEpoch.get(k)||0)+1);__mytvCache.delete(k);__mytvLoads.delete(k);__mytvPersistentDelete(k);}};"
                + "__mytvNet.sleep=ms=>new Promise(resolve=>setTimeout(resolve,Math.max(0,ms|0)));"
                + "const __mytvLimited=async(items,mapper,limit=4)=>{const out=new Array(items.length);let next=0,failed=false;"
                + "const count=Math.min(items.length,Math.max(1,limit|0));await Promise.all(Array.from({length:count},async()=>{"
                + "while(!failed){const i=next++;if(i>=items.length)return;try{out[i]=await mapper(items[i],i);}catch(e){failed=true;throw e;}}}));return out;};"
                + "__mytvNet.batch=(rows,limit=4)=>__mytvLimited(rows,row=>__mytvNet.req(row.url,row.options||{}),limit);"
                + "__mytvNet.map=(rows,mapper,limit=4)=>__mytvLimited(rows,mapper,limit);"
                + "__mytvNet.session=()=>{const id=__mytv_session_create();let closed=false,closePromise=null;const check=()=>{if(closed)throw new Error('Session 已关闭');};"
                + "const cache=new Map(),loads=new Map(),epochs=new Map();const clone=v=>v==null?v:JSON.parse(JSON.stringify(v));"
                + "const load=(k,o,loader)=>{if(loads.has(k))return loads.get(k);const epoch=epochs.get(k)||0;let task=Promise.resolve().then(()=>{check();return loader();}).then(v=>{check();if((epochs.get(k)||0)===epoch&&o.ttl>0)cache.set(k,{value:clone(v),expires:Date.now()+o.ttl});return v;}).finally(()=>{if(loads.get(k)===task)loads.delete(k);});loads.set(k,task);return task;};"
                + "const refresh=(k,o,loader)=>{check();if(!o||!Number.isSafeInteger(o.ttl)||o.ttl<0)throw new TypeError('refresh requires a nonnegative integer ttl');load(k,o,loader).catch(()=>{});};"
                + "const cached=async(k,o,loader)=>{if(!o||!Number.isSafeInteger(o.ttl)||o.ttl<0)throw new TypeError('cached requires a nonnegative integer ttl');if(typeof k!=='string'||!k||k.length>512)throw new TypeError('cached requires a nonempty key of at most 512 characters');const hit=cache.get(k);if(hit&&hit.expires>Date.now())return clone(hit.value);if(hit&&o.stale!==false){refresh(k,o,loader);return clone(hit.value);}return await load(k,o,loader);};"
                + "return {cached,peek:k=>{const v=cache.get(k);return v?clone(v.value):null;},refresh,clearCache:k=>{if(k===undefined){for(const key of new Set([...cache.keys(),...loads.keys()]))epochs.set(key,(epochs.get(key)||0)+1);cache.clear();loads.clear();}else{epochs.set(k,(epochs.get(k)||0)+1);cache.delete(k);loads.delete(k);}},req:async(u,o={})=>{check();const r=JSON.parse(await __mytv_session_req(id,u,JSON.stringify(__mytvNet.options(o))));"
                + "if(r.encoding==='base64'){const s=r.content||'',a='ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';const pad=s.endsWith('==')?2:s.endsWith('=')?1:0;"
                + "const out=new Uint8Array((s.length*3>>2)-pad);let acc=0,bits=0,pos=0;for(let i=0;i<s.length;i++){const c=s.charAt(i);if(c==='=')break;const v=a.indexOf(c);if(v<0)continue;acc=(acc<<6)|v;bits+=6;if(bits>=8){bits-=8;out[pos++]=(acc>>bits)&255;}}r.content=out.buffer;}return r;},"
                + "json:async(u,o={})=>{check();return JSON.parse(await __mytv_session_json(id,u,JSON.stringify(__mytvNet.options(o))));},"
                + "download:async(u,path,o={})=>{check();return __mytv_download(id,u,path,JSON.stringify(__mytvNet.options(o)));},"
                + "ws:async(u,o={})=>{check();return JSON.parse(await __mytv_session_ws(id,u,JSON.stringify(__mytvNet.options(o))));},connect:(u,o,cb)=>{check();return __mytvConnect(id,u,o,cb)},"
                + "getCookie:u=>{check();return __mytv_session_cookie_get(id,u);},setCookie:(u,c)=>{check();return __mytv_session_cookie_set(id,u,c);},"
                + "openStream:(u,o={})=>{check();return __mytvOpenStream(id,u,o);}," 
                + "stream:async(u,o={})=>{check();return __mytvStream(id,u,o);},"
                + "close:()=>{if(!closePromise)closePromise=(async()=>{await __mytvGeneratorCloseSession(id);closed=true;cache.clear();loads.clear();__mytv_session_close(id);})();return closePromise;}};};"
                + "globalThis.sha256X=value=>__mytv_sha256(String(value));"
                + "globalThis.md5X=value=>__mytv_md5(String(value));"
                + "globalThis.aesX=(mode,encrypt,data,dataBase64,key,iv,outputBase64)=>"
                + "__mytv_aes(mode,encrypt,data,dataBase64,key,iv,outputBase64);"
                + "globalThis.console={log:(...a)=>__mytv_log('log',...a),debug:(...a)=>__mytv_log('debug',...a),"
                + "info:(...a)=>__mytv_log('info',...a),warn:(...a)=>__mytv_log('warn',...a),error:(...a)=>__mytv_log('error',...a),"
                + "trace:(...a)=>__mytv_log('debug',...a),assert:(ok,...a)=>{if(!ok)__mytv_log('error',...a);},clear:()=>{}};"
                + "const __mytvLocal={get:k=>{const v=__mytv_local_get(k);return v===null?null:JSON.parse(v);},"
                + "set:(k,v)=>__mytv_local_set(k,JSON.stringify(v)),delete:k=>__mytv_local_delete(k)};"
                + "globalThis.Spider=class Spider{constructor(){this.net=__mytvNet;this.local=__mytvLocal;this.dialog=globalThis.dialog;this.siteKey=globalThis.__mytvSiteKey;"
                + "this.js={eval:async(source,options={})=>{if(options.globals)Object.assign(globalThis,options.globals);return eval(source);}};}"
                + "proxyUrl(params={},local=true){return __mytv_proxy_url(JSON.stringify(params||{}),local);} "
                + "link(name,target){return globalThis.link(name,target);} page(items,pg,limit,total){return globalThis.page(items,pg,limit,total);}"
                + "async init(ext){} homeContent(filter){return {class:[]};} homeVideoContent(){return {list:[]};}"
                + "categoryContent(tid,pg,filter,extend){return {list:[]};} detailContent(ids){return {list:[]};}"
                + "searchContent(key,quick,pg='1'){return {list:[]};} playerContent(flag,id,vipFlags){return {};} liveContent(url){return \"\";}"
                + "destroy(){}};"
                + "globalThis.page=(items,pg,limit,total)=>{pg=Math.max(1,Number(pg));"
                + "if(!Number.isSafeInteger(pg)||!Number.isSafeInteger(limit)||limit<1)throw new RangeError('Invalid page options');"
                + "if(total==null){total=items.length;items=items.slice((pg-1)*limit,pg*limit);}"
                + "if(!Number.isSafeInteger(total)||total<0)throw new RangeError('Invalid page total');"
                + "return {list:items,page:pg,pagecount:Math.max(1,Math.ceil(total/limit)),limit,total};};"
                + "globalThis.link=(name,target)=>{if(!target||typeof target!=='object'||Array.isArray(target))throw new TypeError('link requires a target object');"
                + "return '[a=cr:'+JSON.stringify(target)+'/]'+name+'[/a]';};"
                + "globalThis.randomX=(n=16)=>Array.from({length:n},()=>Math.floor(Math.random()*16).toString(16)).join('');"
                + "globalThis.htmlQuery=(source,plan)=>JSON.parse(__mytv_html_query(source,JSON.stringify(plan)));"
                + "globalThis.proxyUrl=(params={},local=true)=>__mytv_proxy_url(JSON.stringify(params||{}),local);"
                + "globalThis.dialog=(options,callback)=>{if(typeof callback==='function')return Promise.reject(new Error('MyTV Spider Dialog 暂不支持动态 callback'));"
                + "return __mytv_dialog(JSON.stringify(options||{})).then(value=>value?JSON.parse(value):null);};"
                + "globalThis.__mytvCatVod={Spider:globalThis.Spider,net:__mytvNet,local:__mytvLocal,proxyUrl:globalThis.proxyUrl,dialog:globalThis.dialog,"
                + "js:{eval:async(source,options={})=>{if(options.globals)Object.assign(globalThis,options.globals);return eval(source);}},"
                + "htmlQuery:globalThis.htmlQuery,link:globalThis.link,page:globalThis.page,aesX:globalThis.aesX,"
                + "md5X:globalThis.md5X,sha256X:globalThis.sha256X,randomX:globalThis.randomX};";
    }

    private static String stringArg(Object[] args, int index) {
        if (args == null || index >= args.length || args[index] == null) return "";
        return String.valueOf(args[index]);
    }

    private static boolean booleanArg(Object[] args, int index) {
        if (args == null || index >= args.length) return false;
        Object value = args[index];
        return value instanceof Boolean ? (Boolean) value : Boolean.parseBoolean(String.valueOf(value));
    }

    private void ensureOpen() { if (closed) throw new IllegalStateException("QuickJS Spider 已关闭"); }

    private String buildProxyUrl(String paramsJson, boolean localMode) throws Exception {
        JSONObject values = paramsJson == null || paramsJson.trim().isEmpty()
                ? new JSONObject() : new JSONObject(paramsJson);
        Map<String, String> params = new java.util.LinkedHashMap<>();
        java.util.Iterator<String> keys = values.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            Object value = values.opt(key);
            if (!(value instanceof String)) throw new IllegalArgumentException("proxyUrl keys and values must be strings");
            params.put(key, (String) value);
        }
        if (params.containsKey("do") || params.containsKey("siteKey"))
            throw new IllegalArgumentException("proxyUrl params cannot override do/siteKey");
        params.put("do", "js");
        params.put("siteKey", site.key);
        StringBuilder url = new StringBuilder(VodSpiderJavaRuntime.getProxyBaseUrl(site.key, localMode));
        boolean first = true;
        for (Map.Entry<String, String> entry : params.entrySet()) {
            url.append(first ? '?' : '&');
            first = false;
            url.append(URLEncoder.encode(entry.getKey(), "UTF-8"))
                    .append('=').append(URLEncoder.encode(entry.getValue(), "UTF-8"));
        }
        return url.toString();
    }

    /** Pulls QuickJS AsyncGenerator chunks only when the proxy consumer reads. */
    private InputStream generatorInputStream(String id) {
        return new InputStream() {
            private boolean streamClosed;
            private byte[] pending = new byte[0];
            private int pendingOffset;

            @Override public int read() throws java.io.IOException {
                byte[] one = new byte[1];
                int count = read(one, 0, 1);
                return count < 0 ? -1 : one[0] & 0xff;
            }

            @Override public int read(byte[] target, int offset, int length) throws java.io.IOException {
                if (streamClosed) return -1;
                if (target == null) throw new NullPointerException("target");
                if (offset < 0 || length < 0 || length > target.length - offset)
                    throw new IndexOutOfBoundsException();
                if (length == 0) return 0;
                try {
                    while (pendingOffset >= pending.length) {
                        String result = invoke("__mytvGeneratorRead", new Object[]{id},
                                Math.max(15000, site.timeoutSeconds * 1000L));
                        JSONObject chunk = new JSONObject(result);
                        if (chunk.optBoolean("eof", false)) {
                            close();
                            return -1;
                        }
                        JSONArray values = chunk.getJSONArray("content");
                        if (values.length() == 0) continue;
                        pending = new byte[values.length()];
                        for (int i = 0; i < values.length(); i++) {
                            int value = values.getInt(i);
                            if (value < 0 || value > 255)
                                throw new java.io.IOException("QuickJS generator byte out of range");
                            pending[i] = (byte) value;
                        }
                        pendingOffset = 0;
                    }
                    int count = Math.min(length, pending.length - pendingOffset);
                    System.arraycopy(pending, pendingOffset, target, offset, count);
                    pendingOffset += count;
                    return count;
                } catch (Exception failure) {
                    close();
                    throw new java.io.IOException("QuickJS generator stream read failed", failure);
                }
            }

            @Override public void close() {
                if (streamClosed) return;
                streamClosed = true;
                closeGeneratorStreams(id);
                try { invoke("__mytvGeneratorClose", new Object[]{id}, 5000); }
                catch (Exception ignored) { }
                pending = new byte[0];
                pendingOffset = 0;
            }
        };
    }

    static boolean belongsToGenerator(String ownerGenerator, String generatorId) {
        return generatorId != null && generatorId.equals(ownerGenerator);
    }

    private void closeGeneratorStreams(String id) {
        synchronized (streamLifecycleLock) {
            closedGeneratorOwners.add(id);
            cancelPendingStreamOpensLocked(null, id);
            for (Map.Entry<String, StreamHandle> entry : streams.entrySet()) {
                if (belongsToGenerator(entry.getValue().ownerGenerator, id)) closeStream(entry.getKey());
            }
        }
    }

    /** Executes CatVod proxy(params), retaining pull-based streaming bodies. */
    private VodSpiderProxyResponse proxyResponse(Map<String, String> requestParams) throws Exception {
        ensureOpen();
        Map<String, String> params = new java.util.LinkedHashMap<>();
        if (requestParams != null) params.putAll(requestParams);
        params.put("do", "js");
        params.put("siteKey", site.key);
        JSONArray tuple = new JSONArray(invoke("proxy", new Object[]{params},
                Math.max(15000, site.timeoutSeconds * 1000L)));
        if (tuple.length() < 3 || tuple.length() > 4)
            throw new IllegalArgumentException("CatVod QuickJS proxy must return [status,mime,body,headers]");
        int status = tuple.getInt(0);
        String mime = tuple.getString(1);
        Object rawBody = tuple.get(2);
        InputStream body;
        if (rawBody instanceof JSONObject && ((JSONObject) rawBody).has("__mytvGeneratorId")) {
            body = generatorInputStream(((JSONObject) rawBody).getString("__mytvGeneratorId"));
        } else if (rawBody instanceof JSONObject && ((JSONObject) rawBody).has("__mytvStreamId")) {
            String id = ((JSONObject) rawBody).getString("__mytvStreamId");
            body = new InputStream() {
                private boolean streamClosed;
                @Override public int read() throws java.io.IOException {
                    byte[] one = new byte[1];
                    int count = read(one, 0, 1);
                    return count < 0 ? -1 : one[0] & 0xff;
                }
                @Override public int read(byte[] target, int offset, int length) throws java.io.IOException {
                    if (streamClosed) return -1;
                    if (target == null) throw new NullPointerException("target");
                    if (offset < 0 || length < 0 || length > target.length - offset)
                        throw new IndexOutOfBoundsException();
                    if (length == 0) return 0;
                    StreamHandle handle = streams.get(id);
                    if (handle == null) { streamClosed = true; return -1; }
                    byte[] chunk = new byte[Math.min(length, 65536)];
                    int count;
                    try {
                        synchronized (handle.readLock) { count = handle.response.read(chunk); }
                    } catch (Exception failure) {
                        close();
                        throw new java.io.IOException("QuickJS proxy stream read failed", failure);
                    }
                    if (count < 0) { close(); return -1; }
                    System.arraycopy(chunk, 0, target, offset, count);
                    return count;
                }
                @Override public void close() {
                    if (streamClosed) return;
                    streamClosed = true;
                    closeStream(id);
                }
            };
        } else if (rawBody instanceof String) {
            body = new ByteArrayInputStream(((String) rawBody).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } else if (rawBody instanceof JSONArray) {
            JSONArray bytes = (JSONArray) rawBody;
            byte[] binary = new byte[bytes.length()];
            for (int i = 0; i < bytes.length(); i++) {
                int value = bytes.getInt(i);
                if (value < 0 || value > 255) throw new IllegalArgumentException("proxy binary byte out of range");
                binary[i] = (byte) value;
            }
            body = new ByteArrayInputStream(binary);
        } else if (rawBody instanceof JSONObject && ((JSONObject) rawBody).has("__mytvBinary")) {
            JSONArray bytes = ((JSONObject) rawBody).getJSONArray("__mytvBinary");
            byte[] binary = new byte[bytes.length()];
            for (int i = 0; i < bytes.length(); i++) {
                int value = bytes.getInt(i);
                if (value < 0 || value > 255) throw new IllegalArgumentException("proxy binary byte out of range");
                binary[i] = (byte) value;
            }
            body = new ByteArrayInputStream(binary);
        } else {
            throw new IllegalArgumentException("QuickJS proxy body must be a string or net.stream() response");
        }
        Map<String, String> headers = new java.util.LinkedHashMap<>();
        if (tuple.length() == 4 && tuple.opt(3) instanceof JSONObject) {
            JSONObject rawHeaders = tuple.getJSONObject(3);
            java.util.Iterator<String> names = rawHeaders.keys();
            while (names.hasNext()) {
                String name = names.next();
                Object value = rawHeaders.opt(name);
                if (value instanceof String) headers.put(name, (String) value);
                else if (value instanceof JSONArray) {
                    JSONArray values = (JSONArray) value;
                    java.util.List<String> joined = new java.util.ArrayList<>();
                    for (int i = 0; i < values.length(); i++) {
                        Object item = values.opt(i);
                        if (!(item instanceof String)) throw new IllegalArgumentException("proxy header values must be strings");
                        joined.add((String) item);
                    }
                    headers.put(name, String.join(", ", joined));
                } else if (value != null && value != JSONObject.NULL) {
                    throw new IllegalArgumentException("proxy header values must be strings or string arrays");
                }
            }
        }
        return VodSpiderProxyResponse.from(new Object[]{status, mime, body, headers});
    }

    @Override public String homeContent(boolean filter) throws Exception {
        return invoke("homeContent", new Object[]{filter}, 10000);
    }
    @Override public String homeVideoContent() throws Exception {
        return invoke("homeVideoContent", new Object[0], 10000);
    }
    @Override public String categoryContent(String tid, String page, boolean filter,
                                             Map<String, String> extend) throws Exception {
        return invoke("categoryContent", new Object[]{tid, page, filter, extend == null ? new HashMap<>() : extend}, 15000);
    }
    @Override public String detailContent(List<String> ids) throws Exception {
        return invoke("detailContent", new Object[]{ids == null ? Collections.emptyList() : ids}, 15000);
    }
    @Override public String searchContent(String key, boolean quick, String page) throws Exception {
        return invoke("searchContent", new Object[]{key, quick, page == null ? "1" : page}, 15000);
    }
    @Override public String playerContent(String flag, String id, List<String> vipFlags) throws Exception {
        return invoke("playerContent", new Object[]{flag, id, vipFlags == null ? Collections.emptyList() : vipFlags}, 15000);
    }

    /** Runs the CatVod QuickJS danmaku hook and relays bounded batches to the host. */
    @Override public synchronized AutoCloseable danmaku(String id, Consumer<JSONObject> emit)
            throws Exception {
        ensureOpen();
        if (id == null || id.trim().isEmpty() || emit == null)
            throw new IllegalArgumentException("Danmaku ID and emit callback are required");
        String token = decodeSpiderString(invoke("__mytvStartDanmaku", new Object[]{id}, 10000));
        if (token.isEmpty()) return null;
        AtomicBoolean stopped = new AtomicBoolean();
        final ScheduledFuture<?>[] polling = new ScheduledFuture<?>[1];
        final AutoCloseable[] ownedReference = new AutoCloseable[1];
        AutoCloseable owned = () -> {
            if (!stopped.compareAndSet(false, true)) return;
            ScheduledFuture<?> task = polling[0];
            if (task != null) task.cancel(false);
            danmakuSubscriptions.remove(ownedReference[0]);
            if (!closed) invoke("__mytvStopDanmaku", new Object[]{token}, 5000);
        };
        ownedReference[0] = owned;
        danmakuSubscriptions.add(owned);
        try {
            polling[0] = DANMAKU_POLLERS.scheduleWithFixedDelay(() -> {
                if (stopped.get() || closed) return;
                try {
                    String batch = invoke("__mytvPollDanmaku", new Object[]{token}, 5000);
                    JSONArray items = new JSONArray(batch == null || batch.trim().isEmpty() ? "[]" : batch);
                    for (int n = 0; n < items.length(); n++) {
                        JSONObject item = items.optJSONObject(n);
                        if (item != null && !stopped.get()) {
                            try { emit.accept(item); }
                            catch (RuntimeException callbackFailure) {
                                Log.w("MyTVSpider", "Danmaku callback failed", callbackFailure);
                            }
                        }
                    }
                } catch (Exception pollFailure) {
                    if (!stopped.get() && !closed)
                        Log.w("MyTVSpider", "QuickJS danmaku poll failed", pollFailure);
                }
            }, 0, 250, TimeUnit.MILLISECONDS);
        } catch (RuntimeException schedulingFailure) {
            try { owned.close(); } catch (Exception ignored) { }
            throw schedulingFailure;
        }
        return owned;
    }


    /** CatVod liveContent returns raw TXT/M3U or JSON text, not a JSON-quoted string. */
    @Override public String liveContent(String url) throws Exception {
        return decodeSpiderString(invoke("liveContent", new Object[]{url == null ? "" : url}, 15000));
    }

    /** Preserve CatVod action() parity for interactive QuickJS Spider implementations. */
    @Override public String action(String action) throws Exception {
        return decodeSpiderString(invoke("action", new Object[]{action == null ? "" : action}, 10000));
    }

    /** Optional CatVod parser hint; absent hooks safely default to false. */
    @Override public boolean manualVideoCheck() throws Exception {
        return decodeSpiderBoolean(invoke("manualVideoCheck", new Object[0], 5000));
    }

    /** Optional CatVod media sniffing hook; absent hooks safely default to false. */
    @Override public boolean isVideoFormat(String url) throws Exception {
        return decodeSpiderBoolean(invoke("isVideoFormat", new Object[]{url == null ? "" : url}, 5000));
    }

    static boolean decodeSpiderBoolean(String json) {
        try {
            Object value = new org.json.JSONTokener(json == null ? "null" : json).nextValue();
            if (value instanceof Boolean) return (Boolean) value;
            if (value instanceof Number) return ((Number) value).doubleValue() != 0d;
            if (value instanceof String) return Boolean.parseBoolean((String) value);
        } catch (Exception ignored) { }
        return false;
    }

    static String decodeSpiderString(String json) {
        if (json == null || json.trim().isEmpty()) return "";
        try {
            Object value = new org.json.JSONTokener(json).nextValue();
            return value instanceof String ? (String) value : String.valueOf(value);
        } catch (Exception ignored) { return json; }
    }

    @Override public synchronized void close() {
        if (closed) return;
        if (localProxyUrl != null) VodSpiderJavaRuntime.unregisterExternalProxy(site.key, localProxyUrl);
        // Stop network work first; give the Spider's own cleanup hook a short,
        // bounded chance to release script-owned resources before native teardown.
        for (AutoCloseable subscription : new java.util.ArrayList<>(danmakuSubscriptions)) {
            try { subscription.close(); } catch (Exception failure) {
                Log.w("MyTVSpider", "QuickJS danmaku close failed", failure);
            }
        }
        danmakuSubscriptions.clear();
        closeAllStreams();
        moduleSources.clear();
        moduleSourceBytes.set(0);
        net.close();
        for (String id : new java.util.ArrayList<>(sessions.keySet())) closeSession(id);
        try { invoke("__mytvGeneratorCloseAll", new Object[0], 5000); } catch (Exception ignored) { }
        try { invoke("destroy", new Object[0], 5000); }
        catch (Exception ignored) { }
        closed = true;
        try {
            Method cancel = engine.getClass().getMethod("cancelPending");
            cancel.invoke(engine);
        } catch (Exception ignored) { }
        try {
            Method close = engine.getClass().getMethod("close");
            close.invoke(engine);
        } catch (Exception ignored) { }
    }
}
