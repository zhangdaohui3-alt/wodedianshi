package com.wodedianshi.tv;

import com.fongmi.quickjs.QuickJS;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bounded URL module loader for CatVod QuickJS Spider entrypoints.
 *
 * <p>Provides the small, stable CatVod Spider base module locally. The host
 * module is deliberately a separate import so the runtime must inject its
 * per-session capabilities before evaluating an untrusted Spider module.</p>
 */
public final class VodSpiderQuickJsModuleLoader implements QuickJS.ModuleLoader {
    public static final int MAX_MODULE_BYTES = 2 * 1024 * 1024;
    static final String CATVOD_HOST_MODULE = "catvod:host";

    private static final String CATVOD_HOST_SOURCE =
            "const host = globalThis.__mytvCatVodHost;\n" +
            "if (!host || typeof host !== 'object') throw new Error('CatVod host was not injected before Spider startup');\n" +
            "export default host;\n";

    private static final String CATVOD_SDK_SOURCE =
            "import host from 'catvod:host';\n" +
            "export const net = host.net || {};\n" +
            "export const local = host.local || {};\n" +
            "export const js = host.js || {};\n" +
            "export const dialog = host.dialog || (async () => null);\n" +
            "export const wasm = host.wasm || {};\n" +
            "export const proxyUrl = (...args) => host.proxyUrl(...args);\n" +
            "export const danmakuUrl = (...args) => host.danmakuUrl(...args);\n" +
            "export const openWeb = (...args) => host.openWeb(...args);\n" +
            "export const htmlQuery = (...args) => host.htmlQuery(...args);\n" +
            "export const md5X = (...args) => host.md5X(...args);\\n" +
            "export const sha256X = (...args) => host.sha256X(...args);\\n" +
            "export const randomX = (...args) => host.randomX(...args);\\n" +
            "export const aesX = (...args) => host.aesX(...args);\\n" +
            "export const desX = (...args) => host.desX(...args);\\n" +
            "export const rsaX = (...args) => host.rsaX(...args);\\n" +
            "export const joinUrl = (...args) => host.joinUrl(...args);\\n" +
            "export const link = (name, target) => ({name, target});\n" +
            "export const page = (items, pg = '1', limit = 20, total = items.length) => {\n" +
            "  const size = Math.max(1, Number(limit) || 20);\n" +
            "  const current = Math.max(1, Number(pg) || 1);\n" +
            "  return {page: current, pagecount: Math.max(1, Math.ceil(Number(total) / size)), limit: size, total: Number(total), list: items.slice((current - 1) * size, current * size)};\n" +
            "};\n" +
            "export class Spider {\n" +
            "  constructor() { this.siteKey = host.siteKey || ''; this.net = net; this.local = local; this.js = js; this.dialog = dialog; this.wasm = wasm; this.md5X = md5X; this.sha256X = sha256X; this.randomX = randomX; this.aesX = aesX; this.desX = desX; this.rsaX = rsaX; this.joinUrl = joinUrl; }\\n" +
            "  init(extend) {}\n" +
            "  homeContent(filter) { return {class: []}; }\n" +
            "  homeVideoContent() { return {list: []}; }\n" +
            "  categoryContent(tid, pg, filter, extend) { return {list: []}; }\n" +
            "  detailContent(ids) { return {list: []}; }\n" +
            "  searchContent(key, quick, pg = '1') { return {list: []}; }\n" +
            "  playerContent(flag, id, vipFlags) { return {}; }\n" +
            "  liveContent(url) { return ''; }\n" +
            "  manualVideoCheck() { return false; }\n" +
            "  isVideoFormat(url) { return false; }\n" +
            "  proxy(params) { return [404, 'text/plain', '']; }\n" +
            "  action(action) { return {}; }\n" +
            "  danmaku(id, emit) { throw new Error('Spider does not support live danmaku'); }\n" +
            "  destroy() {}\n" +
            "  proxyUrl(params = {}, localOnly = true) { return proxyUrl(params, localOnly); }\n" +
            "  danmakuUrl(id) { return danmakuUrl(id); }\n" +
            "  link(name, target) { return link(name, target); }\n" +
            "  page(items, pg, limit, total) { return page(items, pg, limit, total); }\n" +
            "  log(message) { if (host.log) host.log(String(message)); }\n" +
            "}\n" +
            "export default Spider;\n";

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
        if ("catvod".equals(specifier) || specifier.startsWith("catvod/")
                || CATVOD_HOST_MODULE.equals(specifier))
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
        if ("catvod".equals(name)) return CATVOD_SDK_SOURCE;
        if (CATVOD_HOST_MODULE.equals(name)) return CATVOD_HOST_SOURCE;
        if (name.startsWith("catvod/"))
            throw new IllegalStateException("Unsupported bundled CatVod SDK submodule: " + name);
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

    static String bundledCatVodSdkSource() {
        return CATVOD_SDK_SOURCE;
    }

    static String bundledCatVodHostSource() {
        return CATVOD_HOST_SOURCE;
    }
}
