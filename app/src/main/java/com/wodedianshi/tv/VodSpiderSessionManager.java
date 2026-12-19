package com.wodedianshi.tv;

import android.content.Context;

import java.io.File;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Owns active Java Spider sessions for VOD catalogue and playback calls.
 * Enabled sources execute directly; the manager does not impose a second
 * per-source authorization gate. JavaScript and HTTP extensions remain
 * distinct runtimes and are never misidentified as Java JARs.
 */
public final class VodSpiderSessionManager implements AutoCloseable {
    private static final int MAX_JAR_BYTES = 32 * 1024 * 1024;
    private static final long JAR_REVALIDATE_INTERVAL_MS = 15L * 60L * 1000L;
    private final Context appContext;
    private final Map<String, VodSpiderJavaRuntime> sessions = new ConcurrentHashMap<>();
    private final Map<String, VodSpiderQuickJsRuntime> quickJsSessions = new ConcurrentHashMap<>();
    private final Map<String, VodSpiderPythonRuntime> pythonSessions = new ConcurrentHashMap<>();
    private final Map<String, String> pythonFingerprints = new ConcurrentHashMap<>();
    private final Map<String, Long> pythonCheckedAtMs = new ConcurrentHashMap<>();
    private final Map<String, String> quickJsFingerprints = new ConcurrentHashMap<>();
    private final Map<String, String> siteKeysBySource = new ConcurrentHashMap<>();
    private final Map<String, String> sessionFingerprints = new ConcurrentHashMap<>();
    private final Map<String, String> sessionJarDigests = new ConcurrentHashMap<>();
    private final Map<String, Long> sessionJarCheckedAtMs = new ConcurrentHashMap<>();
    // Keep the last known-good descriptor and immutable JAR path for rollback
    // if a newly downloaded Spider fails during class loading or init().
    private final Map<String, VodSpiderSiteConfig> sessionSites = new ConcurrentHashMap<>();
    private final Map<String, File> sessionJarFiles = new ConcurrentHashMap<>();
    // A slow JAR download must serialize only its own source, never every Spider.
    private final Map<String, Object> sourceLocks = new ConcurrentHashMap<>();
    // CatVod Net/Local/proxy state is shared by siteKey across source IDs.
    // Always acquire namespace lock before source lock.
    private final Map<String, Object> namespaceLocks = new ConcurrentHashMap<>();
    // Invalidates in-flight opens when closeAll/close tears down the session set.
    private volatile long lifecycleGeneration;
    private volatile boolean closed;
    // Blocks new opens while a detached session set is being torn down.
    private boolean closingAll;

    public VodSpiderSessionManager(Context context) {
        if (context == null) throw new IllegalArgumentException("context is required");
        appContext = context.getApplicationContext();
    }

    /** API-23-safe per-source lock creation shared by open() and close(). */
    private Object sourceLock(String sourceId) {
        return getOrCreateSourceLock(sourceLocks, sourceId);
    }

    static Object getOrCreateSourceLock(Map<String, Object> locks, String sourceId) {
        if (locks == null || sourceId == null || sourceId.trim().isEmpty()) {
            throw new IllegalArgumentException("source lock map and source id are required");
        }
        synchronized (locks) {
            Object lock = locks.get(sourceId);
            if (lock == null) {
                lock = new Object();
                locks.put(sourceId, lock);
            }
            return lock;
        }
    }

    /** Stable lock for the CatVod shared Net/Local/proxy namespace. */
    private Object namespaceLock(String siteKey) {
        return getOrCreateSourceLock(namespaceLocks, siteKey);
    }

    private void ensureOpenForStart() {
        synchronized (this) {
            if (closed || closingAll) {
                throw new IllegalStateException("Spider session manager is closing");
            }
        }
    }

    public VodSpiderJavaRuntime open(VodSpiderSiteConfig site) throws Exception {
        ensureOpen();
        if (site == null) throw new IllegalArgumentException("Spider site is required");
        String sourceId = sourceId(site);
        Object namespaceLock = namespaceLock(site.key);
        synchronized (namespaceLock) {
            Object sourceLock = sourceLock(sourceId);
            synchronized (sourceLock) {
                ensureOpenForStart();
                return openLocked(site, sourceId);
            }
        }
    }

    private VodSpiderQuickJsRuntime openQuickJs(VodSpiderSiteConfig site) throws Exception {
        ensureOpen();
        String sourceId = sourceId(site);
        Object namespace = namespaceLock(site.key);
        synchronized (namespace) {
            Object lock = sourceLock(sourceId);
            synchronized (lock) {
            ensureOpenForStart();
            String fingerprint = runtimeConfigFingerprint(site);
            VodSpiderQuickJsRuntime existing = quickJsSessions.get(sourceId);
            if (existing != null && fingerprint.equals(quickJsFingerprints.get(sourceId))) return existing;
            if (existing != null) { quickJsSessions.remove(sourceId); quickJsFingerprints.remove(sourceId); existing.close(); }
            VodSpiderJavaRuntime javaRuntime = sessions.remove(sourceId);
            if (javaRuntime != null) javaRuntime.close();
            VodSpiderPythonRuntime pythonRuntime = pythonSessions.remove(sourceId);
            pythonFingerprints.remove(sourceId);
            pythonCheckedAtMs.remove(sourceId);
            if (pythonRuntime != null) pythonRuntime.close();
            final long generation = lifecycleGeneration;
            VodSpiderQuickJsRuntime created = VodSpiderQuickJsRuntime.open(site);
            boolean stale;
            synchronized (this) {
                stale = closed || generation != lifecycleGeneration;
                if (!stale) {
                    quickJsSessions.put(sourceId, created);
                    quickJsFingerprints.put(sourceId, fingerprint);
                }
            }
            if (stale) {
                closeDetachedRuntime(created);
                throw new IllegalStateException("Spider sessions changed while QuickJS was opening");
            }
            return created;
            }
        }
    }

    private VodSpiderPythonRuntime openPython(VodSpiderSiteConfig site) throws Exception {
        ensureOpen();
        if (site == null) throw new IllegalArgumentException("Spider site is required");
        String sourceId = sourceId(site);
        Object namespace = namespaceLock(site.key);
        synchronized (namespace) {
            Object lock = sourceLock(sourceId);
            synchronized (lock) {
            ensureOpenForStart();
            String fingerprint = runtimeConfigFingerprint(site);
            VodSpiderPythonRuntime existing = pythonSessions.get(sourceId);
            long now = System.currentTimeMillis();
            Long lastChecked = pythonCheckedAtMs.get(sourceId);
            if (existing != null && fingerprint.equals(pythonFingerprints.get(sourceId))
                    && lastChecked != null && now >= lastChecked
                    && now - lastChecked < JAR_REVALIDATE_INTERVAL_MS) return existing;
            if (existing != null) {
                pythonSessions.remove(sourceId);
                pythonFingerprints.remove(sourceId);
                pythonCheckedAtMs.remove(sourceId);
                existing.close();
            }
            VodSpiderJavaRuntime javaRuntime = sessions.remove(sourceId);
            if (javaRuntime != null) javaRuntime.close();
            VodSpiderQuickJsRuntime quickRuntime = quickJsSessions.remove(sourceId);
            quickJsFingerprints.remove(sourceId);
            if (quickRuntime != null) quickRuntime.close();
            final long generation = lifecycleGeneration;
            VodSpiderPythonRuntime created = VodSpiderPythonRuntime.open(appContext, site);
            boolean stale;
            synchronized (this) {
                stale = closed || generation != lifecycleGeneration;
                if (!stale) {
                    pythonSessions.put(sourceId, created);
                    pythonFingerprints.put(sourceId, fingerprint);
                    pythonCheckedAtMs.put(sourceId, now);
                }
            }
            if (stale) {
                closeDetachedRuntime(created);
                throw new IllegalStateException("Spider sessions changed while Python was opening");
            }
            return created;
            }
        }
    }

    private VodSpiderJavaRuntime openLocked(VodSpiderSiteConfig site, String sourceId)
            throws Exception {
        final long openGeneration = lifecycleGeneration;
        String fingerprint = runtimeConfigFingerprint(site);
        VodSpiderJavaRuntime existing = sessions.get(sourceId);
        long now = System.currentTimeMillis();
        boolean sameConfig = existing != null
                && fingerprint.equals(sessionFingerprints.get(sourceId));
        if (sameConfig && !shouldRevalidateJar(sessionJarCheckedAtMs.get(sourceId), now)) {
            return existing;
        }

        String className = site.api;
        VodSpiderRuntimeKind runtimeKind = VodSpiderRuntimeKind.fromApi(className);
        if (runtimeKind != VodSpiderRuntimeKind.JAVA_JAR)
            throw new IllegalArgumentException(VodSpiderRuntimeKind.unsupportedMessage(runtimeKind));
        VodSpiderQuickJsRuntime oldQuick = quickJsSessions.remove(sourceId);
        quickJsFingerprints.remove(sourceId);
        if (oldQuick != null) oldQuick.close();
        VodSpiderPythonRuntime oldPython = pythonSessions.remove(sourceId);
        pythonFingerprints.remove(sourceId);
        if (oldPython != null) oldPython.close();
        if (site.jar == null || site.jar.trim().isEmpty())
            throw new IllegalArgumentException("该 Spider 未配置共享或独立 JAR 地址");

        JarReference reference = JarReference.parse(site.jar);
        final VodSpiderHttpClient.Response downloaded;
        try {
            downloaded = VodSpiderHttpClient.getFollowingRedirects(
                    reference.url, site.headers,
                    Math.min(15, Math.max(1, site.timeoutSeconds)) * 1000,
                    MAX_JAR_BYTES);
            if (downloaded.statusCode != 200)
                throw new java.io.IOException("Spider JAR 下载失败，HTTP " + downloaded.statusCode);
        } catch (java.io.IOException refreshFailure) {
            // A periodic refresh must never take a known-good Spider offline.
            // Keep the current classloader and back off the next network check;
            // a changed descriptor still fails closed because sameConfig is false.
            if (sameConfig) {
                sessionJarCheckedAtMs.put(sourceId, now);
                return existing;
            }
            throw refreshFailure;
        }
        byte[] jarBytes = downloaded.body;
        if (jarBytes == null || jarBytes.length < 4 || jarBytes.length > MAX_JAR_BYTES
                || jarBytes[0] != 'P' || jarBytes[1] != 'K')
            throw new java.io.IOException("下载内容不是有效的 JAR/ZIP 文件");
        if (!reference.expectedMd5.isEmpty()) {
            String actual = md5(jarBytes);
            if (!actual.equalsIgnoreCase(reference.expectedMd5))
                throw new SecurityException("Spider JAR MD5 校验失败");
        }

        String downloadedJarDigest = sha256(jarBytes);
        if (sameConfig && downloadedJarDigest.equals(sessionJarDigests.get(sourceId))) {
            // A remote source may publish a new JAR at the same URL. Revalidate
            // periodically, but keep the live classloader when its bytes are unchanged.
            sessionJarCheckedAtMs.put(sourceId, now);
            return existing;
        }

        // A site key identifies the provider namespace, not a JAR revision.
        // Content-address the installed file so a refreshed JAR never overwrites
        // a path still referenced by an older DexClassLoader.
        File jar = VodSpiderJavaRuntime.installJar(appContext,
                jarFileName(jarBytes), jarBytes);

        // Keep enough information to restore the previous working runtime if
        // the replacement passes download checks but fails class loading/init.
        VodSpiderSiteConfig previousSite = sessionSites.get(sourceId);
        File previousJarFile = sessionJarFiles.get(sourceId);
        String previousJarDigest = sessionJarDigests.get(sourceId);
        Long previousCheckedAt = sessionJarCheckedAtMs.get(sourceId);
        if (existing != null) {
            sessions.remove(sourceId);
            siteKeysBySource.remove(sourceId);
            sessionFingerprints.remove(sourceId);
            existing.close();
        }
        // CatVod siteKey is a shared Net/Local/proxy namespace. Evict a prior
        // identity only after the replacement JAR is safely available locally.
        for (Map.Entry<String, String> row : siteKeysBySource.entrySet()) {
            if (site.key.equals(row.getValue()) && !sourceId.equals(row.getKey())) {
                VodSpiderJavaRuntime previous = sessions.remove(row.getKey());
                if (previous != null) previous.close();
                sessionFingerprints.remove(row.getKey());
                sessionJarDigests.remove(row.getKey());
                sessionJarCheckedAtMs.remove(row.getKey());
                siteKeysBySource.remove(row.getKey(), row.getValue());
            }
        }

        final VodSpiderJavaRuntime runtime;
        try {
            runtime = VodSpiderJavaRuntime.open(
                    appContext, sourceId, site.key, jar, className, site.ext);
        } catch (Exception replacementFailure) {
            // A syntactically valid JAR can still contain an incompatible Spider
            // class or throw from init(). Restore the last known-good revision
            // instead of leaving this provider unavailable after a refresh.
            if (existing != null && previousSite != null
                    && previousJarFile != null && previousJarFile.isFile()) {
                try {
                    VodSpiderJavaRuntime restored = VodSpiderJavaRuntime.open(
                            appContext, sourceId, previousSite.key, previousJarFile,
                            previousSite.api, previousSite.ext);
                    boolean staleRestore;
                    synchronized (this) {
                        staleRestore = closed || openGeneration != lifecycleGeneration;
                        if (!staleRestore) {
                            sessions.put(sourceId, restored);
                            siteKeysBySource.put(sourceId, previousSite.key);
                            sessionFingerprints.put(sourceId, runtimeConfigFingerprint(previousSite));
                            if (previousJarDigest != null) sessionJarDigests.put(sourceId, previousJarDigest);
                            if (previousCheckedAt != null) sessionJarCheckedAtMs.put(sourceId, previousCheckedAt);
                            sessionSites.put(sourceId, previousSite);
                            sessionJarFiles.put(sourceId, previousJarFile);
                        }
                    }
                    if (staleRestore) closeDetachedRuntime(restored);
                } catch (Exception restoreFailure) {
                    replacementFailure.addSuppressed(restoreFailure);
                }
            }
            throw replacementFailure;
        }
        boolean stalePublish;
        synchronized (this) {
            // Publish atomically with closeAll(): a generation check outside this
            // monitor can race with closeAll clearing the maps and resurrect a
            // session after the caller has explicitly closed every Spider.
            stalePublish = closed || openGeneration != lifecycleGeneration;
            if (!stalePublish) {
                sessions.put(sourceId, runtime);
                siteKeysBySource.put(sourceId, site.key);
                sessionFingerprints.put(sourceId, fingerprint);
                sessionJarDigests.put(sourceId, downloadedJarDigest);
                sessionJarCheckedAtMs.put(sourceId, now);
                sessionSites.put(sourceId, site);
                sessionJarFiles.put(sourceId, jar);
            }
        }
        if (stalePublish) {
            closeDetachedRuntime(runtime);
            throw new IllegalStateException("Spider sessions changed while this source was opening");
        }
        return runtime;
    }

    /** Full CatVod Java Spider catalogue entrypoints exposed through one session owner. */
    public String homeContent(VodSpiderSiteConfig site, boolean filter) throws Exception {
        VodSpiderRuntimeKind kind = VodSpiderRuntimeKind.fromApi(site.api);
        if (kind == VodSpiderRuntimeKind.QUICKJS) return openQuickJs(site).homeContent(filter);
        if (kind == VodSpiderRuntimeKind.PYTHON) return openPython(site).homeContent(filter);
        return open(site).homeContent(filter);
    }

    public String homeVideoContent(VodSpiderSiteConfig site) throws Exception {
        VodSpiderRuntimeKind kind = VodSpiderRuntimeKind.fromApi(site.api);
        if (kind == VodSpiderRuntimeKind.QUICKJS) return openQuickJs(site).homeVideoContent();
        if (kind == VodSpiderRuntimeKind.PYTHON) return openPython(site).homeVideoContent();
        return open(site).homeVideoContent();
    }

    public String categoryContent(VodSpiderSiteConfig site, String tid, String page,
                                  boolean filter, Map<String, String> extend) throws Exception {
        VodSpiderRuntimeKind kind = VodSpiderRuntimeKind.fromApi(site.api);
        if (kind == VodSpiderRuntimeKind.QUICKJS) return openQuickJs(site).categoryContent(tid, page, filter, extend);
        if (kind == VodSpiderRuntimeKind.PYTHON) return openPython(site).categoryContent(tid, page, filter, extend);
        return open(site).categoryContent(tid, page, filter, extend);
    }

    public String detailContent(VodSpiderSiteConfig site, List<String> ids) throws Exception {
        VodSpiderRuntimeKind kind = VodSpiderRuntimeKind.fromApi(site.api);
        if (kind == VodSpiderRuntimeKind.QUICKJS) return openQuickJs(site).detailContent(ids);
        if (kind == VodSpiderRuntimeKind.PYTHON) return openPython(site).detailContent(ids);
        return open(site).detailContent(ids);
    }

    public String searchContent(VodSpiderSiteConfig site, String key, boolean quick,
                                String page) throws Exception {
        if (site == null) throw new IllegalArgumentException("Spider site is required");
        if (!site.searchable) throw new IllegalStateException("该 Spider 来源未启用搜索");
        if (VodSpiderRuntimeKind.fromApi(site.api) == VodSpiderRuntimeKind.QUICKJS) return openQuickJs(site).searchContent(key, quick, page);
        if (VodSpiderRuntimeKind.fromApi(site.api) == VodSpiderRuntimeKind.PYTHON) return openPython(site).searchContent(key, quick && site.quickSearch, page);
        return open(site).searchContent(key, quick && site.quickSearch, page);
    }

    public String action(VodSpiderSiteConfig site, String action) throws Exception {
        if (VodSpiderRuntimeKind.fromApi(site.api) == VodSpiderRuntimeKind.QUICKJS) return openQuickJs(site).action(action);
        if (VodSpiderRuntimeKind.fromApi(site.api) == VodSpiderRuntimeKind.PYTHON) return openPython(site).action(action);
        return open(site).action(action);
    }

    public String liveContent(VodSpiderSiteConfig site, String url) throws Exception {
        if (VodSpiderRuntimeKind.fromApi(site.api) == VodSpiderRuntimeKind.QUICKJS) return openQuickJs(site).liveContent(url);
        if (VodSpiderRuntimeKind.fromApi(site.api) == VodSpiderRuntimeKind.PYTHON) return openPython(site).liveContent(url);
        return open(site).liveContent(url);
    }

    public VodSpiderProxyResponse proxyResponse(VodSpiderSiteConfig site,
                                                 Map<String, String> params) throws Exception {
        if (site == null) throw new IllegalArgumentException("Spider site is required");
        VodSpiderRuntimeKind kind = VodSpiderRuntimeKind.fromApi(site.api);
        if (kind == VodSpiderRuntimeKind.QUICKJS) return openQuickJs(site).proxyResponse(params);
        if (kind == VodSpiderRuntimeKind.JAVA_JAR) return open(site).proxyResponse(params);
        if (kind == VodSpiderRuntimeKind.PYTHON) return openPython(site).proxyResponse(params);
        throw new IllegalArgumentException(VodSpiderRuntimeKind.unsupportedMessage(kind));
    }

    /** Owns a live Spider danmaku subscription until the caller closes it or the session ends. */
    public AutoCloseable danmaku(VodSpiderSiteConfig site, String episodeId,
                                 java.util.function.Consumer<org.json.JSONObject> emit)
            throws Exception {
        if (site == null) throw new IllegalArgumentException("Spider site is required");
        if (episodeId == null || episodeId.trim().isEmpty() || emit == null)
            throw new IllegalArgumentException("danmaku episode id and callback are required");
        if (VodSpiderRuntimeKind.fromApi(site.api) == VodSpiderRuntimeKind.QUICKJS) {
            return openQuickJs(site).danmaku(episodeId, emit);
        }
        if (VodSpiderRuntimeKind.fromApi(site.api) == VodSpiderRuntimeKind.PYTHON) {
            return openPython(site).danmaku(episodeId, emit);
        }
        return open(site).danmaku(episodeId, emit);
    }

    public boolean manualVideoCheck(VodSpiderSiteConfig site) throws Exception {
        if (VodSpiderRuntimeKind.fromApi(site.api) == VodSpiderRuntimeKind.QUICKJS) return openQuickJs(site).manualVideoCheck();
        if (VodSpiderRuntimeKind.fromApi(site.api) == VodSpiderRuntimeKind.PYTHON) return openPython(site).manualVideoCheck();
        return open(site).manualVideoCheck();
    }

    public boolean isVideoFormat(VodSpiderSiteConfig site, String url) throws Exception {
        if (VodSpiderRuntimeKind.fromApi(site.api) == VodSpiderRuntimeKind.QUICKJS) return openQuickJs(site).isVideoFormat(url);
        if (VodSpiderRuntimeKind.fromApi(site.api) == VodSpiderRuntimeKind.PYTHON) return openPython(site).isVideoFormat(url);
        return open(site).isVideoFormat(url);
    }

    /**
     * Executes the Java/JAR CatVod playerContent entrypoint and hands every direct
     * quality route to the same episode route group used by other Spider runtimes.
     * Parser-required responses are deliberately not exposed as playable media.
     */
    public VodEpisodeRoutePolicy.RouteGroup playerContentRoutes(
            VodSpiderSiteConfig site, String flag, String episodeId, String episodeName,
            List<String> vipFlags) throws Exception {
        if (site == null) throw new IllegalArgumentException("Spider site is required");
        if (episodeId == null || episodeId.trim().isEmpty()
                || episodeName == null || episodeName.trim().isEmpty()) {
            throw new IllegalArgumentException("episode identity is required");
        }
        String payload;
        if (VodSpiderRuntimeKind.fromApi(site.api) == VodSpiderRuntimeKind.QUICKJS) payload = openQuickJs(site).playerContent(flag, episodeId, vipFlags);
        else if (VodSpiderRuntimeKind.fromApi(site.api) == VodSpiderRuntimeKind.PYTHON) payload = openPython(site).playerContent(flag, episodeId, vipFlags);
        else payload = open(site).playerContent(flag, episodeId, vipFlags);
        VodSpiderProtocol.PlayResult play = VodSpiderProtocol.parsePlayerContent(payload);
        if (play.kind == VodSpiderProtocol.PlayKind.NEEDS_PARSER) {
            // Resolve Spider JX first, then the source's compatible TVBox type-1
            // parsers. Only a validated HTTP media URL enters the route pool.
            List<VodSpiderParserResolver.Resolved> resolvedRoutes =
                    VodSpiderParserResolver.resolveAll(
                            play, site.headers, site.timeoutSeconds, site.parsers);
            return VodEpisodeRoutePolicy.Candidate.spiderResolvedPlayResults(
                    sourceId(site), episodeId, episodeName, resolvedRoutes);
        }
        if (play.kind != VodSpiderProtocol.PlayKind.DIRECT) {
            throw new IllegalStateException("Spider playerContent returned no valid playable route");
        }
        return VodEpisodeRoutePolicy.Candidate.spiderPlayResult(
                sourceId(site), episodeId, episodeName, play, site.headers);
    }

    public synchronized VodSpiderJavaRuntime find(VodSpiderSiteConfig site) {
        if (site == null || closed
                || VodSpiderRuntimeKind.fromApi(site.api) != VodSpiderRuntimeKind.JAVA_JAR) return null;
        String id = sourceId(site);
        VodSpiderJavaRuntime runtime = sessions.get(id);
        if (runtime == null) return null;
        return runtimeConfigFingerprint(site).equals(sessionFingerprints.get(id))
                ? runtime : null;
    }

    /** Finds only a live QuickJS session with a matching descriptor fingerprint. */
    public synchronized VodSpiderPythonRuntime findPython(VodSpiderSiteConfig site) {
        if (site == null || closed
                || VodSpiderRuntimeKind.fromApi(site.api) != VodSpiderRuntimeKind.PYTHON) return null;
        String id = sourceId(site);
        VodSpiderPythonRuntime runtime = pythonSessions.get(id);
        if (runtime == null) return null;
        return runtimeConfigFingerprint(site).equals(pythonFingerprints.get(id)) ? runtime : null;
    }

    public synchronized VodSpiderQuickJsRuntime findQuickJs(VodSpiderSiteConfig site) {
        if (site == null || closed
                || VodSpiderRuntimeKind.fromApi(site.api) != VodSpiderRuntimeKind.QUICKJS) return null;
        String id = sourceId(site);
        VodSpiderQuickJsRuntime runtime = quickJsSessions.get(id);
        if (runtime == null) return null;
        return runtimeConfigFingerprint(site).equals(quickJsFingerprints.get(id))
                ? runtime : null;
    }

    public void close(VodSpiderSiteConfig site) {
        if (site == null) return;
        String sourceId = sourceId(site);
        Object namespace = namespaceLock(site.key);
        synchronized (namespace) {
        Object sourceLock = sourceLock(sourceId);
        // Keep namespace then source lock for teardown, matching every open path.
        synchronized (sourceLock) {
            VodSpiderJavaRuntime runtime;
            VodSpiderQuickJsRuntime quickRuntime;
            VodSpiderPythonRuntime pythonRuntime;
            synchronized (this) {
                runtime = sessions.remove(sourceId);
                quickRuntime = quickJsSessions.remove(sourceId);
                pythonRuntime = pythonSessions.remove(sourceId);
                pythonFingerprints.remove(sourceId);
                pythonCheckedAtMs.remove(sourceId);
                quickJsFingerprints.remove(sourceId);
                siteKeysBySource.remove(sourceId);
                sessionFingerprints.remove(sourceId);
                sessionJarDigests.remove(sourceId);
                sessionJarCheckedAtMs.remove(sourceId);
                sessionSites.remove(sourceId);
                sessionJarFiles.remove(sourceId);
            }
            // Runtime shutdown can wait for a blocked Spider invocation. Never
            // hold the manager monitor while waiting for that invocation.
            closeDetachedRuntime(pythonRuntime);
            closeDetachedRuntime(quickRuntime);
            closeDetachedRuntime(runtime);
        }
        }
    }

    public void closeAll() {
        final java.util.List<AutoCloseable> detached =
                new java.util.ArrayList<AutoCloseable>();
        synchronized (this) {
            while (closingAll) {
                try { wait(); }
                catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted while waiting for Spider shutdown", interrupted);
                }
            }
            closingAll = true;
            lifecycleGeneration++;
            detached.addAll(sessions.values());
            detached.addAll(pythonSessions.values());
            detached.addAll(quickJsSessions.values());
            sessions.clear();
            quickJsSessions.clear();
            quickJsFingerprints.clear();
            pythonSessions.clear();
            pythonFingerprints.clear();
            pythonCheckedAtMs.clear();
            siteKeysBySource.clear();
            sessionFingerprints.clear();
            sessionJarDigests.clear();
            sessionJarCheckedAtMs.clear();
            sessionSites.clear();
            sessionJarFiles.clear();
        }
        // Drain any open/close operation that entered before the barrier.
        // Every open path holds namespace before source, so this waits for
        // in-flight opens without taking locks in the reverse order.
        final java.util.List<Object> activeNamespaceLocks =
                new java.util.ArrayList<Object>();
        synchronized (namespaceLocks) {
            activeNamespaceLocks.addAll(namespaceLocks.values());
        }
        // Every open path holds namespace before source. Draining namespaces
        // therefore also drains opens queued on their source locks, without
        // taking locks in the reverse order.
        for (Object namespace : activeNamespaceLocks) {
            synchronized (namespace) {
                // Acquiring and releasing each lock is the lifecycle barrier.
            }
        }
        try {
            closeDetachedRuntimes(detached);
        } finally {
            synchronized (this) {
                closingAll = false;
                notifyAll();
            }
        }
    }

    static void closeDetachedRuntimes(Iterable<? extends AutoCloseable> runtimes) {
        if (runtimes == null) return;
        for (AutoCloseable runtime : runtimes) {
            if (runtime == null) continue;
            try { runtime.close(); } catch (Exception ignored) { }
        }
    }

    private static void closeDetachedRuntime(AutoCloseable runtime) {
        if (runtime == null) return;
        try { runtime.close(); } catch (Exception ignored) { }
    }

    private void ensureOpen() {
        synchronized (this) {
            while (closingAll && !closed) {
                try { wait(); }
                catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted while waiting for Spider shutdown", interrupted);
                }
            }
            if (closed) throw new IllegalStateException("Spider session manager is closed");
        }
    }

    @Override public void close() {
        synchronized (this) {
            if (closed) return;
            closed = true;
        }
        closeAll();
    }

    /** Revalidate same-URL JARs periodically without downloading on every Spider call. */
    static boolean shouldRevalidateJar(Long lastCheckedAtMs, long nowMs) {
        return lastCheckedAtMs == null || lastCheckedAtMs <= 0L || nowMs < lastCheckedAtMs
                || nowMs - lastCheckedAtMs >= JAR_REVALIDATE_INTERVAL_MS;
    }

    /** Stable fingerprint of fields that affect a live Java Spider runtime. */
    static String runtimeConfigFingerprint(VodSpiderSiteConfig site) {
        if (site == null) throw new IllegalArgumentException("Spider site is required");
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            updateFingerprint(digest, site.key);
            updateFingerprint(digest, site.api);
            updateFingerprint(digest, site.jar);
            updateFingerprint(digest, site.ext);
            updateFingerprint(digest, String.valueOf(site.timeoutSeconds));
            java.util.TreeMap<String, String> headers = new java.util.TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER);
            headers.putAll(site.headers);
            for (Map.Entry<String, String> header : headers.entrySet()) {
                updateFingerprint(digest, header.getKey());
                updateFingerprint(digest, header.getValue());
            }
            byte[] hash = digest.digest();
            StringBuilder result = new StringBuilder(hash.length * 2);
            for (byte value : hash) result.append(String.format(java.util.Locale.ROOT, "%02x", value & 0xff));
            return result.toString();
        } catch (Exception failure) {
            throw new IllegalStateException("Spider runtime fingerprint unavailable", failure);
        }
    }

    private static void updateFingerprint(MessageDigest digest, String value) {
        byte[] bytes = (value == null ? "" : value).getBytes(StandardCharsets.UTF_8);
        digest.update((byte) (bytes.length >>> 24));
        digest.update((byte) (bytes.length >>> 16));
        digest.update((byte) (bytes.length >>> 8));
        digest.update((byte) bytes.length);
        digest.update(bytes);
    }
    public static String sourceId(VodSpiderSiteConfig site) {
        return "spider:" + sha256(site.key + "|" + site.api + "|" + site.jar);
    }

    static String jarFileName(byte[] bytes) {
        if (bytes == null || bytes.length < 4 || bytes.length > MAX_JAR_BYTES
                || bytes[0] != 'P' || bytes[1] != 'K') {
            throw new IllegalArgumentException("valid JAR bytes are required");
        }
        return "spider-" + sha256(bytes) + ".jar";
    }

    private static String sha256(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte item : digest) result.append(String.format(java.util.Locale.ROOT,
                    "%02x", item & 0xff));
            return result.toString();
        } catch (Exception failure) {
            throw new IllegalStateException("SHA-256 is unavailable", failure);
        }
    }

    private static String md5(byte[] bytes) throws Exception {
        byte[] digest = MessageDigest.getInstance("MD5").digest(bytes);
        StringBuilder result = new StringBuilder(digest.length * 2);
        for (byte value : digest) result.append(String.format(java.util.Locale.ROOT, "%02x", value & 0xff));
        return result.toString();
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte item : digest) result.append(String.format(java.util.Locale.ROOT, "%02x", item & 0xff));
            return result.toString();
        } catch (Exception failure) {
            throw new IllegalStateException("SHA-256 is unavailable", failure);
        }
    }

    private static final class JarReference {
        final String url;
        final String expectedMd5;

        private JarReference(String url, String expectedMd5) {
            this.url = url;
            this.expectedMd5 = expectedMd5;
        }

        static JarReference parse(String raw) throws Exception {
            String value = raw.trim();
            String md5 = "";
            int marker = value.toLowerCase(java.util.Locale.ROOT).indexOf(";md5;");
            if (marker >= 0) {
                md5 = value.substring(marker + 5).trim();
                value = value.substring(0, marker).trim();
                if (md5.startsWith("http://") || md5.startsWith("https://")) {
                    VodSpiderHttpClient.Response response =
                            VodSpiderHttpClient.getFollowingRedirects(md5, null, 10000, 256);
                    if (response.statusCode != 200)
                        throw new java.io.IOException("Spider JAR MD5 下载失败，HTTP " + response.statusCode);
                    md5 = response.bodyUtf8().trim();
                }
                if (!md5.matches("(?i)[0-9a-f]{32}"))
                    throw new IllegalArgumentException("Spider JAR ;md5; 值无效");
            }
            URI uri = VodSpiderHttpClient.validateHttpUrl(value);
            return new JarReference(uri.toString(), md5);
        }
    }
}
