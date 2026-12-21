package com.wodedianshi.tv;

import android.content.Context;
import android.webkit.CookieManager;

import dalvik.system.DexClassLoader;

import java.io.File;
import java.io.FileOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import org.json.JSONObject;

/**
 * Native Java/JAR adapter for TVBox/CatVod type-3 Spider implementations.
 *
 * The JAR is loaded from the app-private Spider directory and executes in the
 * app process. Enabled sources are not blocked by per-source consent prompts.
 * Calls are serialized because legacy Spider classes keep mutable cookies,
 * filters and playback state in instance fields.
 *
 * This adapter deliberately does not pretend to sandbox Java bytecode. JARs
 * execute in the app process; use only sources the user explicitly trusts.
 */
public final class VodSpiderJavaRuntime implements VodSpiderRuntime {
    private static final int MAX_JAR_BYTES = 32 * 1024 * 1024;
    private static final String PRIVATE_DIR = "vod_spider";
    private static final String CATVOD_BASE_CLASS = "com.github.catvod.crawler.Spider";
    private static final String CATVOD_STATIC_PROXY = "com.github.catvod.spider.Proxy";
    private static final Map<String, DexClassLoader> JAR_LOADERS = new ConcurrentHashMap<>();
    private static final Set<String> INITIALIZED_JARS = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private static final Map<String, Object> JAR_LOCKS = new ConcurrentHashMap<>();
    // Serialize installation within this process: File.renameTo may replace an existing target.
    private static final Object JAR_INSTALL_LOCK = new Object();
    private static volatile VodSpiderLocalProxyServer LOCAL_PROXY_SERVER;
    private static final Map<String, String> SITE_PROXY_URLS = new ConcurrentHashMap<>();
    private static volatile String LAST_SITE_KEY;

    private final DexClassLoader loader;
    private final String siteKey;
    private String localProxyUrl;
    private final Object spider;
    private boolean closed;
    private final Set<AutoCloseable> danmakuSubscriptions = Collections.newSetFromMap(new ConcurrentHashMap<AutoCloseable, Boolean>());

    private VodSpiderJavaRuntime(DexClassLoader loader, Object spider, String siteKey) {
        this.loader = loader;
        this.spider = spider;
        this.siteKey = siteKey;
    }

    /**
     * Installs a downloaded Spider JAR into app-private storage.
     * The caller is responsible for fetching the bytes and verifying any
     * publisher checksum/signature before calling this method.
     */
    public static File installJar(Context context, String fileName, byte[] bytes) throws Exception {
        synchronized (JAR_INSTALL_LOCK) {
            return installJarLocked(context, fileName, bytes);
        }
    }

    private static File installJarLocked(Context context, String fileName, byte[] bytes) throws Exception {
        if (context == null) throw new IllegalArgumentException("context is required");
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_JAR_BYTES)
            throw new IllegalArgumentException("Spider JAR must be 1 byte..32 MiB");
        if (fileName == null || !fileName.matches("[A-Za-z0-9_.-]{1,96}\\.jar"))
            throw new IllegalArgumentException("invalid Spider JAR filename");

        File root = context.getDir(PRIVATE_DIR, Context.MODE_PRIVATE).getCanonicalFile();
        if (!root.exists() && !root.mkdirs()) throw new IllegalStateException("cannot create Spider directory");
        File target = new File(root, fileName).getCanonicalFile();
        if (!target.getParentFile().equals(root)) throw new SecurityException("Spider JAR path escaped private directory");

        // The process-wide lock closes the check/rename race. Never replace a
        // path that a DexClassLoader may already have mapped.
        if (target.exists()) {
            if (!fileMatches(target, bytes))
                throw new SecurityException("Spider JAR content-address collision");
            return target;
        }

        File temp = File.createTempFile(fileName, ".part", root);
        try (FileOutputStream output = new FileOutputStream(temp, false)) {
            output.write(bytes);
            output.getFD().sync();
        } catch (Exception failure) {
            //noinspection ResultOfMethodCallIgnored
            temp.delete();
            throw failure;
        }
        if (!temp.renameTo(target)) {
            if (target.isFile() && fileMatches(target, bytes)) {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
                return target;
            }
            //noinspection ResultOfMethodCallIgnored
            temp.delete();
            throw new IllegalStateException("cannot install Spider JAR");
        }
        return target;
    }

    /**
     * Loads one Java Spider session. sourceId is retained as the stable local
     * source identity for session ownership and diagnostics.
     */
    /** Exact byte comparison for immutable content-addressed JAR reuse. */
    static boolean fileMatches(File file, byte[] expected) throws IOException {
        if (file == null || expected == null || !file.isFile()
                || file.length() != expected.length) return false;
        try (FileInputStream input = new FileInputStream(file)) {
            for (byte value : expected) {
                int actual = input.read();
                if (actual < 0 || actual != (value & 0xff)) return false;
            }
            return input.read() == -1;
        }
    }

    public static VodSpiderJavaRuntime open(Context context, String sourceId,
                                            File jarFile, String className,
                                            String extend) throws Exception {
        return open(context, sourceId, sourceId, jarFile, className, extend);
    }

    /**
     * Opens a Spider with separate local source identity and CatVod site key.
     * siteKey is the TVBox site's key used by Net, Local and proxyUrl routing.
     */
    public static VodSpiderJavaRuntime open(Context context, String sourceId, String siteKey,
                                            File jarFile, String className,
                                            String extend) throws Exception {
        return open(context, sourceId, siteKey, jarFile, className, extend,
                Collections.emptyMap());
    }

    /** Opens a Spider and binds its source defaults to the shared proxy route. */
    public static VodSpiderJavaRuntime open(Context context, String sourceId, String siteKey,
                                            File jarFile, String className, String extend,
                                            Map<String, String> defaultHeaders) throws Exception {
        if (context == null) throw new IllegalArgumentException("context is required");
        if (sourceId == null || sourceId.trim().isEmpty())
            throw new IllegalArgumentException("sourceId is required");
        if (siteKey == null || siteKey.trim().isEmpty())
            throw new IllegalArgumentException("siteKey is required");
        if (!isValidClassName(className))
            throw new IllegalArgumentException("invalid Spider class name");
        if (jarFile == null) throw new IllegalArgumentException("Spider JAR is required");

        File root = context.getDir(PRIVATE_DIR, Context.MODE_PRIVATE).getCanonicalFile();
        File jar = jarFile.getCanonicalFile();
        if (!jar.isFile() || !jar.getParentFile().equals(root) || jar.length() <= 0
                || jar.length() > MAX_JAR_BYTES)
            throw new SecurityException("Spider JAR must be a valid file in app-private Spider storage");

        File optimized = new File(context.getCodeCacheDir(), "vod_spider_dex");
        if (!optimized.exists() && !optimized.mkdirs())
            throw new IllegalStateException("cannot create Spider optimized directory");

        // Complete all non-executing compatibility checks before running the
        // extension constructor or init hook. Class loading and constructor
        // lookup do not execute Spider code.
        final Class<?> spiderBase;
        try {
            spiderBase = context.getClassLoader().loadClass(CATVOD_BASE_CLASS);
            validateCatVodHostApi(context.getClassLoader());
        } catch (ClassNotFoundException | NoClassDefFoundError missingHostApi) {
            throw new IllegalStateException("CatVod host SDK is incomplete; missing "
                    + missingHostApi.getMessage(), missingHostApi);
        } catch (NoSuchMethodException | NoSuchFieldException incompatibleHostApi) {
            throw new IllegalStateException("CatVod host SDK has incompatible Net/Local constructors",
                    incompatibleHostApi);
        }

        String jarKey = jar.getCanonicalPath() + "#" + jar.length()
                + "#" + jar.lastModified();
        DexClassLoader dex = cachedDexLoader(jarKey, jar, optimized, context.getClassLoader());
        Object instance = null;
        String registeredProxyUrl = null;
        try {
            String resolvedClassName = resolveCatVodClassName(className);
            Class<?> type = dex.loadClass(resolvedClassName);
            if (!spiderBase.isAssignableFrom(type))
                throw new IllegalArgumentException("Java Spider must extend " + CATVOD_BASE_CLASS
                        + ": " + resolvedClassName);
            Constructor<?> constructor = type.getDeclaredConstructor();
            if (!Modifier.isPublic(constructor.getModifiers())) constructor.setAccessible(true);

            com.github.catvod.Runtime.setContext(context.getApplicationContext());
            // Match the published JarLoader lifecycle: optional JAR-wide Init runs
            // once per cached JAR loader, after authorization and before instances.
            initializeJarOnce(jarKey, dex, context.getApplicationContext());
            instance = constructor.newInstance();
            injectCatVodHost(instance, context.getClassLoader(), siteKey);
            VodSpiderJavaRuntime runtime = new VodSpiderJavaRuntime(dex, instance, siteKey);
            // Bind the source before init: Spider.proxyUrl() may be called during init.
            registeredProxyUrl = runtime.registerLocalProxy(defaultHeaders);
            // CatVod Java contract: init(Context, String). Older TVBox classes may omit init.
            Method init = findMethod(type, "init", new Object[]{context.getApplicationContext(),
                    extend == null ? "" : extend}, false);
            if (init != null) runtime.invokeResolved(init, context.getApplicationContext(),
                    extend == null ? "" : extend);
            return runtime;
        } catch (Throwable failure) {
            if (registeredProxyUrl != null) {
                SITE_PROXY_URLS.remove(siteKey, registeredProxyUrl);
                if (siteKey.equals(LAST_SITE_KEY)) LAST_SITE_KEY = firstRegisteredSiteKey();
                if (LOCAL_PROXY_SERVER != null) LOCAL_PROXY_SERVER.unregister(registeredProxyUrl);
            }
            if (instance != null) {
                // Match normal teardown ordering even when init fails after host
                // injection: close network/JS resources before source cleanup.
                try {
                    Method close = findMethod(instance.getClass(), "close", new Object[0], false);
                    if (close != null) close.invoke(instance);
                } catch (Throwable ignored) { }
                try {
                    Method destroy = findMethod(instance.getClass(), "destroy", new Object[0], false);
                    if (destroy != null) destroy.invoke(instance);
                } catch (Throwable ignored) { }
            }
            if (failure instanceof Exception) throw (Exception) failure;
            throw new IllegalStateException("Spider class initialization failed", failure);
        }
    }

    private static DexClassLoader cachedDexLoader(String jarKey, File jar,
                                                    File optimized, ClassLoader parent) {
        DexClassLoader existing = JAR_LOADERS.get(jarKey);
        if (existing != null) return existing;
        synchronized (JAR_LOADERS) {
            existing = JAR_LOADERS.get(jarKey);
            if (existing != null) return existing;
            DexClassLoader created = new DexClassLoader(jar.getAbsolutePath(),
                    optimized.getAbsolutePath(), null, parent);
            JAR_LOADERS.put(jarKey, created);
            return created;
        }
    }

    /** API-23-safe replacement for ConcurrentHashMap.computeIfAbsent(). */
    static Object jarLock(String jarKey) {
        Object lock = JAR_LOCKS.get(jarKey);
        if (lock != null) return lock;
        synchronized (JAR_LOCKS) {
            lock = JAR_LOCKS.get(jarKey);
            if (lock == null) {
                lock = new Object();
                JAR_LOCKS.put(jarKey, lock);
            }
            return lock;
        }
    }

    /** Avoid Java 8 Stream APIs that are not present on Android 6.0 (API 23). */
    static String firstRegisteredSiteKey() {
        for (String key : SITE_PROXY_URLS.keySet()) return key;
        return null;
    }

    /** Runs a JAR-wide CatVod Init hook exactly once for a cached JAR revision. */
    static void initializeJarOnce(String jarKey, ClassLoader loader, Context context)
            throws Exception {
        if (jarKey == null || jarKey.trim().isEmpty()) {
            throw new IllegalArgumentException("JAR cache key is required");
        }
        Object lock = jarLock(jarKey);
        synchronized (lock) {
            if (INITIALIZED_JARS.contains(jarKey)) return;
            invokeOptionalInit(loader, context);
            INITIALIZED_JARS.add(jarKey);
        }
    }

    /**
     * Verifies the complete parent-loaded Java Spider ABI before consuming
     * one-time user consent or executing any JAR code. A Spider base class by
     * itself is insufficient: Net(Cookies, siteKey) and Local(siteKey) are
     * mandatory parts of the CatVod host contract.
     */
    static void validateCatVodHostApi(ClassLoader hostLoader)
            throws ClassNotFoundException, NoSuchMethodException, NoSuchFieldException {
        if (hostLoader == null) throw new IllegalArgumentException("host loader is required");
        Class<?> spider = Class.forName(CATVOD_BASE_CLASS, false, hostLoader);
        Class<?> net = Class.forName("com.github.catvod.net.Net", false, hostLoader);
        Class<?> cookies = Class.forName(
                "com.github.catvod.net.Net$Cookies", false, hostLoader);
        Class<?> netOptions = Class.forName(
                "com.github.catvod.net.NetOptions", false, hostLoader);
        Class<?> local = Class.forName(
                "com.github.catvod.utils.Local", false, hostLoader);
        Class<?> proxy = Class.forName("com.github.catvod.Proxy", false, hostLoader);
        Class<?> js = Class.forName("com.github.catvod.utils.Js", false, hostLoader);
        if (!cookies.isInterface()) {
            throw new NoSuchMethodException("CatVod Net.Cookies must be an interface");
        }
        net.getConstructor(cookies, String.class);
        net.getMethod("requestStreamAsync", String.class, netOptions);
        netOptions.getMethod("from", String.class);
        local.getConstructor(String.class);
        spider.getMethod("proxyUrl", Map.class, boolean.class);
        spider.getField("js");
        js.getMethod("eval", String.class);
        proxy.getMethod("getUrl", String.class, boolean.class);
    }

    /**
     * Injects the same three host fields that FongMi JarLoader supplies to
     * every Java Spider: siteKey, Net(Cookies, siteKey), and Local(siteKey).
     * The CatVod SDK remains parent-loaded so extension JARs share these exact
     * host API class identities instead of packaging duplicate copies.
     */
    static void injectCatVodHost(Object spider, ClassLoader hostLoader,
                                 String siteKey) throws Exception {
        if (spider == null || hostLoader == null || siteKey == null
                || siteKey.trim().isEmpty()) {
            throw new IllegalArgumentException("Spider, host loader and site key are required");
        }
        Field siteKeyField = findField(spider.getClass(), "siteKey");
        Field netField = findField(spider.getClass(), "net");
        Field localField = findField(spider.getClass(), "local");
        Class<?> netType = Class.forName("com.github.catvod.net.Net", true, hostLoader);
        Class<?> cookiesType = Class.forName(
                "com.github.catvod.net.Net$Cookies", true, hostLoader);
        Class<?> localType = Class.forName(
                "com.github.catvod.utils.Local", true, hostLoader);
        if (siteKeyField.getType() != String.class
                || !netType.isAssignableFrom(netField.getType())
                || !localType.isAssignableFrom(localField.getType())
                || !cookiesType.isInterface()) {
            throw new IllegalStateException("Incompatible CatVod Net/Local host API");
        }
        Object cookies = java.lang.reflect.Proxy.newProxyInstance(
                cookiesType.getClassLoader(), new Class<?>[]{cookiesType},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if ("getCookie".equals(name) && args != null && args.length == 1) {
                        try {
                            String value = CookieManager.getInstance().getCookie(
                                    String.valueOf(args[0]));
                            return value == null ? "" : value;
                        } catch (RuntimeException unavailable) {
                            return "";
                        }
                    }
                    if ("setCookie".equals(name) && args != null && args.length == 2) {
                        try {
                            CookieManager manager = CookieManager.getInstance();
                            manager.setCookie(String.valueOf(args[0]), String.valueOf(args[1]));
                            manager.flush();
                            return true;
                        } catch (RuntimeException unavailable) {
                            return false;
                        }
                    }
                    if ("toString".equals(name)) return "MyTV-CatVod-CookieBridge";
                    if ("hashCode".equals(name)) return System.identityHashCode(proxy);
                    if ("equals".equals(name)) return proxy == (args == null ? null : args[0]);
                    throw new UnsupportedOperationException("Unsupported CatVod cookie method: " + name);
                });
        Object net = netType.getConstructor(cookiesType, String.class)
                .newInstance(cookies, siteKey);
        try {
            Object local = localType.getConstructor(String.class).newInstance(siteKey);
            siteKeyField.set(spider, siteKey);
            netField.set(spider, net);
            localField.set(spider, local);
        } catch (Exception failure) {
            closeHostObject(net);
            throw failure;
        }
    }

    private static Field findField(Class<?> type, String name) throws NoSuchFieldException {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                Field field = current.getDeclaredField(name);
                if (!field.isAccessible()) field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) {
                // Continue through the CatVod Spider base class hierarchy.
            }
        }
        throw new NoSuchFieldException("CatVod Spider host field not found: " + name);
    }

    private static void closeHostObject(Object value) {
        if (value == null) return;
        try {
            Method close = value.getClass().getMethod("close");
            close.invoke(value);
        } catch (Exception ignored) {
        }
    }

    /**
     * Runs the optional CatVod JAR bootstrap hook. Official CatVod JARs may
     * provide com.github.catvod.spider.Init.init(Context) for shared setup.
     * Absence is valid; a present hook that fails must fail the load rather
     * than silently continue with a partially initialized extension.
     */
    static void invokeOptionalInit(ClassLoader loader, Context context) throws Exception {
        final Class<?> initClass;
        try {
            initClass = Class.forName("com.github.catvod.spider.Init", true, loader);
        } catch (ClassNotFoundException absent) {
            return;
        }
        final Method init;
        try {
            init = initClass.getMethod("init", Context.class);
        } catch (NoSuchMethodException invalidHook) {
            throw new IllegalStateException(
                    "CatVod Init class must expose public static init(Context)", invalidHook);
        }
        if (!Modifier.isStatic(init.getModifiers())) {
            throw new IllegalStateException(
                    "CatVod Init.init(Context) must be static");
        }
        try {
            init.invoke(null, context);
        } catch (InvocationTargetException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            if (cause instanceof Error) throw (Error) cause;
            throw failure;
        }
    }

    public synchronized String homeContent(boolean filter) throws Exception {
        return invokeString("homeContent", filter);
    }

    public synchronized String homeVideoContent() throws Exception {
        return invokeString("homeVideoContent");
    }

    public synchronized String categoryContent(String tid, String page, boolean filter,
                                               Map<String, String> extend) throws Exception {
        return invokeString("categoryContent", tid, page, filter,
                new HashMap<>(extend == null ? new HashMap<>() : extend));
    }

    public synchronized String detailContent(List<String> ids) throws Exception {
        return invokeString("detailContent", new ArrayList<>(ids == null
                ? new ArrayList<>() : ids));
    }

    public synchronized String searchContent(String key, boolean quick, String page) throws Exception {
        ensureOpen();
        Method paged = findMethod(spider.getClass(), "searchContent",
                new Object[]{key, quick, page}, false);
        if (paged != null) return stringResult(invokeResolved(paged, key, quick, page));
        return invokeString("searchContent", key, quick);
    }

    public synchronized String playerContent(String flag, String id,
                                              List<String> vipFlags) throws Exception {
        return invokeString("playerContent", flag, id, new ArrayList<>(vipFlags == null
                ? new ArrayList<>() : vipFlags));
    }

    /** Executes the TVBox CatVod type-2 Json{key} or type-3 Mix{key} JAR parser. */
    @Override public synchronized String parseExtended(
            int type,String parserKey,String parserName,String flag,String webUrl,
            List<VodSpiderSiteConfig.ParserEndpoint> parsers) throws Exception {
        ensureOpen();
        if(type!=2&&type!=3)throw new IllegalArgumentException("unsupported JAR parser type");
        if(parserKey==null||!parserKey.matches("[A-Za-z0-9_$.-]{1,128}"))
            throw new IllegalArgumentException("invalid JAR parser key");
        String prefix=type==2?"com.github.catvod.parser.Json":"com.github.catvod.parser.Mix";
        Class<?> parserClass=loader.loadClass(prefix+parserKey);
        Object result;
        if(type==2){
            Method parse=parserClass.getMethod("parse",LinkedHashMap.class,String.class);
            result=invokeStaticResolved(parse,VodSpiderParserResolver.buildJsonExtMap(parsers),webUrl);
        }else{
            Method parse=parserClass.getMethod("parse",LinkedHashMap.class,String.class,
                    String.class,String.class);
            // CatVod's actual JarLoader invokes Mix.parse(jxs, name, flag, url).
            result=invokeStaticResolved(parse,VodSpiderParserResolver.buildJsonMixMap(parsers),
                    parserName==null?"":parserName,flag==null?"":flag,webUrl);
        }
        if(result instanceof JSONObject)return ((JSONObject)result).toString();
        if(result instanceof String)return (String)result;
        if(result==null)throw new IllegalStateException("JAR扩展解析器返回空结果");
        return String.valueOf(result);
    }

    @Override public synchronized boolean manualVideoCheck() throws Exception {
        ensureOpen();
        return invokeOptionalBoolean(spider,"manualVideoCheck");
    }

    @Override public synchronized boolean isVideoFormat(String url) throws Exception {
        ensureOpen();
        return invokeOptionalBoolean(spider,"isVideoFormat",url);
    }

    public synchronized String action(String action) throws Exception {
        return invokeString("action", action);
    }

    /** Starts the CatVod live-danmaku hook and owns its cancellation lifecycle. */
    public synchronized AutoCloseable danmaku(String id, Consumer<JSONObject> emit)
            throws Exception {
        ensureOpen();
        if (id == null || id.trim().isEmpty() || emit == null)
            throw new IllegalArgumentException("Danmaku ID and emit callback are required");
        Method method = findMethod(spider.getClass(), "danmaku",
                new Object[]{id, emit}, false);
        if (method == null) return null;
        Object result = invokeResolved(method, id, emit);
        if (result == null) return null;
        if (!(result instanceof AutoCloseable))
            throw new IllegalStateException("CatVod danmaku(id, emit) must return AutoCloseable");
        AutoCloseable source = (AutoCloseable) result;
        AtomicBoolean stopped = new AtomicBoolean();
        final AutoCloseable[] ownedReference = new AutoCloseable[1];
        AutoCloseable owned = () -> {
            if (!stopped.compareAndSet(false, true)) return;
            danmakuSubscriptions.remove(ownedReference[0]);
            source.close();
        };
        ownedReference[0] = owned;
        danmakuSubscriptions.add(owned);
        if (closed) owned.close();
        return owned;
    }

    /** CatVod Java Spider live-source entry point. */
    public synchronized String liveContent(String url) throws Exception {
        return invokeString("liveContent", url);
    }

    /**
     * Returns the Spider's native proxy tuple/object; the playback proxy layer
     * owns any returned InputStream and must close it after delivery.
     *
     * Some CatVod JAR configurations expose proxy(Map) on a static
     * com.github.catvod.spider.Proxy class instead of the Spider instance.
     */
    public synchronized Object proxy(Map<String, String> params) throws Exception {
        ensureOpen();
        Map<String, String> safeParams = new HashMap<>(params == null
                ? new HashMap<>() : params);
        Method instanceProxy = findMethod(spider.getClass(), "proxy",
                new Object[]{safeParams}, false);
        Object instanceResult = null;
        if (instanceProxy != null) {
            instanceResult = invokeResolved(instanceProxy, safeParams);
            if (!isProxyNotFound(instanceResult)) return instanceResult;
        }

        try {
            Class<?> proxyType = loader.loadClass(CATVOD_STATIC_PROXY);
            Method staticProxy = findStaticMethod(proxyType, "proxy",
                    new Object[]{safeParams});
            if (staticProxy != null) return invokeStaticResolved(staticProxy, safeParams);
        } catch (ClassNotFoundException ignored) {
            // Older JARs may not provide the optional static proxy entry point.
        }
        if (instanceProxy != null) return instanceResult;
        throw new NoSuchMethodException("Spider proxy(Map) or "
                + CATVOD_STATIC_PROXY + ".proxy(Map) not found");
    }

    /** Typed Java-stream proxy result for the VOD playback bridge. */
    public synchronized VodSpiderProxyResponse proxyResponse(Map<String, String> params)
            throws Exception {
        return VodSpiderProxyResponse.from(proxy(params));
    }

    /**
     * Registers this Spider's proxy(Map) behind the process-wide loopback HTTP
     * endpoint. The returned URL can be assigned to the Media3 MediaItem. Range
     * and conditional headers from the player are merged into the flattened
     * CatVod proxy parameter map, while do/siteKey remain host-owned.
     */
    public synchronized String registerLocalProxy(Map<String, String> params) throws IOException {
        ensureOpen();
        if (localProxyUrl != null) return localProxyUrl;
        final Map<String, String> base = new HashMap<>(params == null
                ? new HashMap<>() : params);
        for (Map.Entry<String, String> entry : base.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null)
                throw new IllegalArgumentException("CatVod proxy parameters must be non-null strings");
        }
        base.put("siteKey", siteKey);
        VodSpiderLocalProxyServer server = localProxyServer();
        localProxyUrl = server.register(base, requestParams -> {
            Map<String, String> merged = new HashMap<>(requestParams);
            merged.put("siteKey", siteKey);
            if (base.containsKey("do")) merged.put("do", base.get("do"));
            return proxyResponse(merged);
        });
        SITE_PROXY_URLS.put(siteKey, localProxyUrl);
        LAST_SITE_KEY = siteKey;
        return localProxyUrl;
    }

    /** Host endpoint lookup used by the clean-room CatVod Spider proxyUrl API. */
    public static String getProxyBaseUrl(String siteKey, boolean local) {
        String value = SITE_PROXY_URLS.get(siteKey);
        if (value == null || value.isEmpty()) throw new IllegalStateException("Spider proxy endpoint is not registered");
        if (local) return value;
        try {
            // Match CatVod's contract: local=true is loopback; local=false is
            // reachable by other devices on the same LAN.
            return VodSpiderLocalProxyServer.toLanUrl(
                    value, VodSpiderLocalProxyServer.getLanAddress());
        } catch (IOException failure) {
            throw new IllegalStateException(
                    "CatVod LAN proxy requested but no active private IPv4 address is available",
                    failure);
        }
    }

    public static String getDefaultProxyBaseUrl(boolean local) {
        String key = LAST_SITE_KEY;
        if (key == null) throw new IllegalStateException("No Spider proxy endpoint is registered");
        return getProxyBaseUrl(key, local);
    }

    private static VodSpiderLocalProxyServer localProxyServer() throws IOException {
        VodSpiderLocalProxyServer current = LOCAL_PROXY_SERVER;
        if (current != null) return current;
        synchronized (VodSpiderJavaRuntime.class) {
            current = LOCAL_PROXY_SERVER;
            if (current == null) {
                current = new VodSpiderLocalProxyServer();
                current.startServer();
                LOCAL_PROXY_SERVER = current;
            }
        }
        return current;
    }

    /** Registers a non-Java Spider against the same CatVod proxy endpoint. */
    static String registerExternalProxy(String siteKey,
                                        VodSpiderLocalProxyServer.ProxyHandler handler)
            throws IOException {
        return registerExternalProxy(siteKey, Collections.emptyMap(), handler);
    }

    static String registerExternalProxy(String siteKey, Map<String, String> defaultHeaders,
                                        VodSpiderLocalProxyServer.ProxyHandler handler)
            throws IOException {
        if (siteKey == null || siteKey.trim().isEmpty() || handler == null)
            throw new IllegalArgumentException("siteKey and proxy handler are required");
        String previous = SITE_PROXY_URLS.get(siteKey);
        if (previous != null && LOCAL_PROXY_SERVER != null) {
            LOCAL_PROXY_SERVER.unregister(previous);
        }
        String url = localProxyServer().register(defaultHeaders, handler);
        SITE_PROXY_URLS.put(siteKey, url);
        LAST_SITE_KEY = siteKey;
        return url;
    }

    static void unregisterExternalProxy(String siteKey, String url) {
        if (siteKey == null || url == null) return;
        SITE_PROXY_URLS.remove(siteKey, url);
        VodSpiderLocalProxyServer server = LOCAL_PROXY_SERVER;
        if (server != null) server.unregister(url);
        if (siteKey.equals(LAST_SITE_KEY)) LAST_SITE_KEY = firstRegisteredSiteKey();
    }

    public synchronized boolean manualVideoCheck() throws Exception {
        ensureOpen();
        return invokeOptionalBoolean(spider, "manualVideoCheck");
    }

    public synchronized boolean isVideoFormat(String url) throws Exception {
        ensureOpen();
        return invokeOptionalBoolean(spider, "isVideoFormat", url);
    }

    /** Optional CatVod hooks must not make otherwise compatible legacy JARs fail. */
    static boolean invokeOptionalBoolean(Object target, String methodName, Object... args)
            throws Exception {
        if (target == null) return false;
        Method method = findMethod(target.getClass(), methodName, args, false);
        if (method == null) return false;
        Object result;
        try {
            if (!method.isAccessible()) method.setAccessible(true);
            result = method.invoke(target, args);
        } catch (InvocationTargetException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            throw new IllegalStateException("Spider optional hook failed: " + methodName, cause);
        }
        return result instanceof Boolean && (Boolean) result;
    }

    private String invokeString(String name, Object... args) throws Exception {
        return stringResult(invoke(name, args));
    }

    private static String stringResult(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private Object invoke(String name, Object... args) throws Exception {
        ensureOpen();
        Method method = findMethod(spider.getClass(), name, args, true);
        return invokeResolved(method, args);
    }

    private Object invokeResolved(Method method, Object... args) throws Exception {
        try {
            if (!method.isAccessible()) method.setAccessible(true);
            return method.invoke(spider, args);
        } catch (InvocationTargetException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            throw new IllegalStateException("Spider method failed: " + method.getName(), cause);
        }
    }

    

    static boolean isProxyNotFound(Object response) {
        Object status = null;
        if (response instanceof Object[]) {
            Object[] values = (Object[]) response;
            if (values.length == 0) return false;
            status = values[0];
        } else if (response instanceof List) {
            List<?> values = (List<?>) response;
            if (values.isEmpty()) return false;
            status = values.get(0);
        } else if (response != null) {
            // CatVod-compatible legacy spiders may return NanoHTTPD.Response
            // instead of the documented tuple. Its getStatus() returns an
            // IStatus object, whose getRequestStatus() carries the HTTP code.
            try {
                Method getter = response.getClass().getMethod("getStatus");
                status = getter.invoke(response);
            } catch (Exception unsupportedResponse) {
                return false;
            }
        }
        if (status instanceof Number) {
            return ((Number) status).intValue() == 404;
        }
        if (status != null) {
            try {
                Method codeGetter = status.getClass().getMethod("getRequestStatus");
                Object code = codeGetter.invoke(status);
                return code instanceof Number && ((Number) code).intValue() == 404;
            } catch (Exception unsupportedStatus) {
                return false;
            }
        }
        return false;
    }

    private static Object invokeStaticResolved(Method method, Object... args) throws Exception {
        try {
            if (!method.isAccessible()) method.setAccessible(true);
            return method.invoke(null, args);
        } catch (InvocationTargetException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            throw new IllegalStateException("Spider static method failed: "
                    + method.getName(), cause);
        }
    }

    /** Package-visible for deterministic tests of CatVod's optional static proxy. */
    static Method findStaticMethod(Class<?> type, String name, Object[] args) {
        Method best = null;
        int bestScore = Integer.MIN_VALUE;
        for (Method candidate : type.getDeclaredMethods()) {
            if (!candidate.getName().equals(name)
                    || candidate.getParameterTypes().length != args.length
                    || !Modifier.isStatic(candidate.getModifiers())) continue;
            int score = compatibilityScore(candidate.getParameterTypes(), args);
            if (isBetterOverload(candidate, best, args, score, bestScore)) {
                best = candidate;
                bestScore = score;
            }
        }
        return bestScore < 0 ? null : best;
    }

    /** Package-visible for deterministic overload-resolution tests. */
    static Method findMethod(Class<?> type, String name, Object[] args,
                             boolean required) throws NoSuchMethodException {
        Method best = null;
        int bestScore = Integer.MIN_VALUE;
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            for (Method candidate : current.getDeclaredMethods()) {
                if (!candidate.getName().equals(name)
                        || candidate.getParameterTypes().length != args.length
                        || Modifier.isStatic(candidate.getModifiers())) continue;
                int score = compatibilityScore(candidate.getParameterTypes(), args);
                if (isBetterOverload(candidate, best, args, score, bestScore)) {
                best = candidate;
                bestScore = score;
            }
            }
        }
        if (best == null || bestScore < 0) {
            if (required) throw new NoSuchMethodException("Spider method not found: " + name);
            return null;
        }
        return best;
    }


    /**
     * Reflection does not guarantee declaration order. CatVod JARs frequently
     * overload methods with Collection/List or legacy/new signatures, so ties
     * must prefer the narrowest compatible parameter types rather than whichever
     * method the Dex runtime happens to enumerate first.
     */
    private static boolean isBetterOverload(Method candidate, Method current, Object[] args,
                                            int candidateScore, int currentScore) {
        if (current == null || candidateScore > currentScore) return true;
        if (candidateScore < currentScore) return false;
        Class<?>[] candidateTypes = candidate.getParameterTypes();
        Class<?>[] currentTypes = current.getParameterTypes();
        boolean candidateNarrower = false;
        boolean currentNarrower = false;
        for (int i = 0; i < candidateTypes.length; i++) {
            Class<?> next = wrap(candidateTypes[i]);
            Class<?> previous = wrap(currentTypes[i]);
            if (next.equals(previous)) continue;
            if (previous.isAssignableFrom(next)) candidateNarrower = true;
            else if (next.isAssignableFrom(previous)) currentNarrower = true;
            else if (args[i] == null) continue;
        }
        if (candidateNarrower != currentNarrower) return candidateNarrower;
        Class<?> candidateOwner = candidate.getDeclaringClass();
        Class<?> currentOwner = current.getDeclaringClass();
        if (currentOwner.isAssignableFrom(candidateOwner)
                && !candidateOwner.equals(currentOwner)) return true;
        if (candidateOwner.isAssignableFrom(currentOwner)
                && !candidateOwner.equals(currentOwner)) return false;
        return candidate.toGenericString().compareTo(current.toGenericString()) < 0;
    }

    private static int compatibilityScore(Class<?>[] types, Object[] args) {
        int score = 0;
        for (int i = 0; i < types.length; i++) {
            Class<?> expected = wrap(types[i]);
            Object actual = args[i];
            if (actual == null) {
                if (types[i].isPrimitive()) return -1;
                score += 1;
            } else if (expected.equals(actual.getClass())) {
                score += 4;
            } else if (expected.isAssignableFrom(actual.getClass())) {
                score += 2;
            } else {
                return -1;
            }
        }
        return score;
    }

    private static Class<?> wrap(Class<?> type) {
        if (!type.isPrimitive()) return type;
        if (type == boolean.class) return Boolean.class;
        if (type == int.class) return Integer.class;
        if (type == long.class) return Long.class;
        if (type == double.class) return Double.class;
        if (type == float.class) return Float.class;
        if (type == short.class) return Short.class;
        if (type == byte.class) return Byte.class;
        if (type == char.class) return Character.class;
        return type;
    }

    static boolean isValidClassName(String value) {
        return value != null && value.length() <= 256
                && value.matches("[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)*");
    }

    /**
     * CatVod configs commonly use api="csp_Foo" while the JAR class is
     * com.github.catvod.spider.Foo. Fully-qualified custom names remain intact.
     */
    static String resolveCatVodClassName(String configuredName) {
        if (!isValidClassName(configuredName))
            throw new IllegalArgumentException("invalid Spider class name");
        if (configuredName.startsWith("csp_") && configuredName.indexOf('.') < 0) {
            String simpleName = configuredName.substring(4);
            if (simpleName.isEmpty())
                throw new IllegalArgumentException("invalid CatVod csp_ class name");
            return "com.github.catvod.spider." + simpleName;
        }
        return configuredName;
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("Spider runtime is closed");
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        if (localProxyUrl != null && LOCAL_PROXY_SERVER != null) {
            LOCAL_PROXY_SERVER.unregister(localProxyUrl);
            SITE_PROXY_URLS.remove(siteKey, localProxyUrl);
            if (siteKey.equals(LAST_SITE_KEY)) LAST_SITE_KEY = firstRegisteredSiteKey();
            localProxyUrl = null;
        }
        Throwable failure = null;
        // Stop source-owned live subscriptions before closing the Spider's network runtime.
        for (AutoCloseable subscription : new ArrayList<>(danmakuSubscriptions)) {
            try { subscription.close(); }
            catch (Throwable stopFailure) {
                if (failure == null) failure = stopFailure;
                else if (failure != stopFailure) failure.addSuppressed(stopFailure);
            }
        }
        danmakuSubscriptions.clear();
        // CatVod's host loader closes the Spider first (JS/network resources), then
        // invokes destroy() for source-specific cleanup. Keep that exact ordering.
        failure = invokeShutdownHook("close", failure);
        failure = invokeShutdownHook("destroy", failure);
        if (failure instanceof RuntimeException) throw (RuntimeException) failure;
        if (failure instanceof Error) throw (Error) failure;
        if (failure != null) throw new IllegalStateException("Spider shutdown failed", failure);
        // DexClassLoader has no close API. The optimized code remains app-private and is
        // replaced by Android's code-cache cleanup when the app updates or clears its cache.
    }

    private Throwable invokeShutdownHook(String name, Throwable previous) {
        try {
            Method hook = findMethod(spider.getClass(), name, new Object[0], false);
            if (hook != null) invokeResolved(hook);
        } catch (Throwable failure) {
            if (previous == null) return failure;
            if (previous != failure) previous.addSuppressed(failure);
        }
        return previous;
    }
}
