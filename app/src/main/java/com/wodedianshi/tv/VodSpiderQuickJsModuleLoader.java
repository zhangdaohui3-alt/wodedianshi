package com.wodedianshi.tv;

import com.fongmi.quickjs.QuickJS;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bounded URL module loader for CatVod QuickJS Spider entrypoints.
 *
 * <p>The loader deliberately does not synthesize the CatVod SDK: the matching
 * host module must be installed by the runtime before a Spider can execute.
 * Relative imports are resolved against the importing module URL and fetched
 * with the site's headers, preserving authenticated provider modules.</p>
 */
public final class VodSpiderQuickJsModuleLoader implements QuickJS.ModuleLoader {
    public static final int MAX_MODULE_BYTES = 2 * 1024 * 1024;
    private final String entryUrl;
    private final Map<String, String> headers;
    private final int timeoutMs;
    private final Map<String, String> sourceCache = new ConcurrentHashMap<>();

    public VodSpiderQuickJsModuleLoader(String entryUrl, Map<String, String> headers,
                                        int timeoutSeconds) throws Exception {
        this.entryUrl = VodSpiderHttpClient.validateHttpUrl(entryUrl).toString();
        this.headers = headers == null ? new LinkedHashMap<String, String>()
                : new LinkedHashMap<>(headers);
        this.timeoutMs = Math.min(30000, Math.max(1000, timeoutSeconds * 1000));
    }

    @Override public String normalize(String base, String name) {
        return normalizeModuleName(base, name, entryUrl);
    }

    static String normalizeModuleName(String base, String name, String entryUrl) {
        if (name == null || name.trim().isEmpty())
            throw new IllegalArgumentException("QuickJS module name is empty");
        String specifier = name.trim();
        if ("catvod".equals(specifier) || specifier.startsWith("catvod/"))
            return specifier;
        try {
            URI target;
            if (specifier.startsWith("./") || specifier.startsWith("../")) {
                URI parent = URI.create(base == null || base.isEmpty() ? entryUrl : base);
                target = parent.resolve(specifier).normalize();
            } else {
                target = URI.create(specifier).normalize();
            }
            return VodSpiderHttpClient.validateHttpUrl(target.toString()).toString();
        } catch (Exception invalid) {
            throw new IllegalArgumentException("Unsupported Spider module import: " + specifier, invalid);
        }
    }

    @Override public String load(String name) {
        if (name == null || name.trim().isEmpty())
            throw new IllegalArgumentException("QuickJS module name is empty");
        if ("catvod".equals(name) || name.startsWith("catvod/")) {
            throw new IllegalStateException("CatVod JavaScript SDK module is not installed: " + name);
        }
        String cached = sourceCache.get(name);
        if (cached != null) return cached;
        try {
            Map<String, String> requestHeaders = VodSpiderHttpClient.headersForOrigin(
                    entryUrl, name, headers);
            VodSpiderHttpClient.Response response = VodSpiderHttpClient.getFollowingRedirects(
                    name, requestHeaders, timeoutMs, MAX_MODULE_BYTES);
            if (response.statusCode != 200)
                throw new java.io.IOException("Spider module download failed, HTTP " + response.statusCode);
            if (response.body == null || response.body.length == 0
                    || response.body.length > MAX_MODULE_BYTES)
                throw new java.io.IOException("Spider module is empty or exceeds 2 MiB");
            String source = response.bodyUtf8();
            if (source.trim().isEmpty())
                throw new java.io.IOException("Spider module contains no source");
            sourceCache.put(name, source);
            return source;
        } catch (Exception failure) {
            throw new IllegalStateException("Cannot load Spider module: " + name, failure);
        }
    }

    @Override public String url(String name) {
        return name != null && name.startsWith("http") ? name : null;
    }

    public void clear() {
        sourceCache.clear();
    }

    int cachedModuleCount() {
        return sourceCache.size();
    }
}
