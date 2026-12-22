package com.wodedianshi.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * TVBox type-0 parser: load parserUrl + pageUrl in a hidden WebView and
 * return the first request URL accepted by the imported sniffing rules.
 * All WebView lifecycle operations are confined to the main thread.
 */
public final class VodWebViewSniffer {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** Internal sentinel: sniff the supplied page itself, as FongMi does after JAR parsing. */
    private static final String DIRECT_PAGE_TARGET = "mytv-internal-direct-page";
    private static final int MAX_RULE_SCRIPTS = 32;
    private static final int MAX_SCRIPT_CHARS = 8192;
    private VodWebViewSniffer() { }

    public static VodSpiderParserResolver.Resolved resolve(Context context,
            String parserUrl, String pageUrl, Map<String,String> requestHeaders,
            String rulesJson, String clickScript, int timeoutSeconds) throws Exception {
        if (context == null) throw new IllegalArgumentException("WebView context is required");
        if (Looper.myLooper() == Looper.getMainLooper())
            throw new IllegalStateException("WebView sniffing must run off the main thread");
        String target = buildTargetUrl(parserUrl, pageUrl);
        VodWebRuleMatcher matcher = VodWebRuleMatcher.fromConfig(
                rulesJson == null ? "" : rulesJson);
        if (matcher.size() == 0)
            throw new IOException("type=0网页解析缺少可用的TVBox hosts/regex嗅探规则");
        CountDownLatch completed = new CountDownLatch(1);
        AtomicReference<VodSpiderParserResolver.Resolved> result = new AtomicReference<>();
        // Let redirect/resource callbacks settle before returning the first match.
        // Reusing one runnable makes the quiet window restart for every later match.
        Runnable settleCapture = completed::countDown;
        AtomicReference<Exception> failure = new AtomicReference<>();
        AtomicReference<WebView> viewRef = new AtomicReference<>();
        AtomicBoolean destroyed = new AtomicBoolean(false);
        int timeoutMs = Math.max(1500, Math.min(20000, timeoutSeconds * 1000));
        Runnable destroy = () -> {
            WebView view = viewRef.getAndSet(null);
            if (view != null && destroyed.compareAndSet(false, true)) {
                try { view.stopLoading(); } catch (RuntimeException ignored) { }
                try { view.loadUrl("about:blank"); } catch (RuntimeException ignored) { }
                try { view.setWebViewClient(null); } catch (RuntimeException ignored) { }
                try { view.destroy(); } catch (RuntimeException ignored) { }
            }
        };
        MAIN.post(() -> {
            WebView web = null;
            try {
                web = new WebView(context);
                viewRef.set(web);
                WebSettings settings = web.getSettings();
                settings.setJavaScriptEnabled(true);
                settings.setDomStorageEnabled(true);
                settings.setMediaPlaybackRequiresUserGesture(false);
                String configuredAgent = headerValue(requestHeaders, "User-Agent");
                if (!configuredAgent.isEmpty()) settings.setUserAgentString(configuredAgent);
                String configuredCookie = headerValue(requestHeaders, "Cookie");
                if (!configuredCookie.isEmpty()) {
                    try {
                        CookieManager.getInstance().setAcceptCookie(true);
                        CookieManager.getInstance().setCookie(target, configuredCookie);
                        CookieManager.getInstance().flush();
                    } catch (RuntimeException ignored) { }
                }
                web.setWebViewClient(new WebViewClient() {
                    @Override public boolean shouldOverrideUrlLoading(WebView v, String url) {
                        return false;
                    }
                    @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest request) {
                        return false;
                    }
                    @Override public void onPageStarted(WebView v, String url, Bitmap icon) { }
                    @Override public void onPageFinished(WebView v, String url) {
                        runScripts(v, scriptsForPage(rulesJson, pageUrl, clickScript), 0);
                    }
                    @Override public android.webkit.WebResourceResponse shouldInterceptRequest(
                            WebView v, WebResourceRequest request) {
                        if (request != null) capture(request.getUrl().toString(),
                                request.getRequestHeaders(), pageUrl, matcher,
                                requestHeaders, result, completed, settleCapture);
                        return null;
                    }
                    @Override public android.webkit.WebResourceResponse shouldInterceptRequest(
                            WebView v, String url) {
                        capture(url, Collections.emptyMap(), pageUrl, matcher,
                                requestHeaders, result, completed, settleCapture);
                        return null;
                    }
                    // Some WebView versions expose only the pre-redirect URL to
                    // shouldInterceptRequest. Observe loaded resources as a fallback
                    // so a rule matching the final redirected media URL can still win.
                    @Override public void onLoadResource(WebView v, String url) {
                        // This callback has no request-header argument. Reconstruct only
                        // the missing browser context; keep explicit Spider headers intact.
                        capture(url, resourceFallbackHeaders(v, requestHeaders), pageUrl, matcher,
                                requestHeaders, result, completed, settleCapture);
                    }
                });
                Map<String,String> loadHeaders = safeHeaders(requestHeaders);
                web.loadUrl(target, loadHeaders);
            } catch (Exception error) {
                failure.set(error);
                completed.countDown();
                if (web != null) {
                    viewRef.set(web);
                    destroy.run();
                }
            }
        });
        final boolean found;
        try {
            found = completed.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            MAIN.post(destroy);
            Thread.currentThread().interrupt();
            throw interrupted;
        }
        MAIN.post(destroy);
        if (!found) throw new IOException("TVBox type=0网页嗅探超时（"+timeoutMs+"ms）");
        if (failure.get() != null) throw failure.get();
        VodSpiderParserResolver.Resolved resolved = result.get();
        if (resolved == null) throw new IOException("网页已加载，但规则未嗅探到可播放媒体请求");
        return resolved;
    }

    private static void capture(String url, Map<String,String> observedHeaders,
            String pageUrl, VodWebRuleMatcher matcher, Map<String,String> defaults,
            AtomicReference<VodSpiderParserResolver.Resolved> result, CountDownLatch done,
            Runnable settleCapture) {
        if (url == null || !matcher.matches(pageUrl, url)) return;
        LinkedHashMap<String,String> headers = new LinkedHashMap<>(safeHeaders(defaults));
        if (observedHeaders != null) {
            for (Map.Entry<String,String> entry : observedHeaders.entrySet()) {
                if (entry == null || entry.getKey() == null || entry.getValue() == null) continue;
                String name = entry.getKey().trim();
                String value = entry.getValue().trim();
                if (validHeader(name, value) && !isTransportHeader(name))
                    putHeader(headers, name, value);
            }
        }
        try {
            String cookie = CookieManager.getInstance().getCookie(url);
            if (cookie != null && !cookie.trim().isEmpty()
                    && !VodRequestHeaders.containsHeader(headers, "Cookie"))
                putHeader(headers, "Cookie", cookie);
        } catch (RuntimeException ignored) { }
        // Do not return the first matching request immediately: on some WebView
        // versions it is the pre-redirect URL. Prefer the latest matching resource
        // observed during a short quiet window so the final media URL can replace it.
        result.set(new VodSpiderParserResolver.Resolved(url, headers));
        MAIN.post(() -> {
            MAIN.removeCallbacks(settleCapture);
            MAIN.postDelayed(settleCapture, 650L);
        });
    }

    private static Map<String,String> resourceFallbackHeaders(WebView view,
            Map<String,String> defaults) {
        LinkedHashMap<String,String> fallback = new LinkedHashMap<>();
        if (view == null) return fallback;
        if (!VodRequestHeaders.containsHeader(defaults, "Referer")) {
            String referer = view.getUrl();
            if (isHttp(referer)) putHeader(fallback, "Referer", referer);
        }
        if (!VodRequestHeaders.containsHeader(defaults, "User-Agent")) {
            try {
                String agent = view.getSettings().getUserAgentString();
                if (agent != null && !agent.trim().isEmpty())
                    putHeader(fallback, "User-Agent", agent.trim());
            } catch (RuntimeException ignored) { }
        }
        return fallback;
    }

    private static void runScripts(WebView view, List<String> scripts, int index) {
        if (view == null || index >= scripts.size()) return;
        try {
            view.evaluateJavascript(scripts.get(index), ignored ->
                    runScripts(view, scripts, index + 1));
        } catch (RuntimeException ignored) {
            runScripts(view, scripts, index + 1);
        }
    }

    private static List<String> scriptsForPage(String rulesJson, String pageUrl, String clickScript) {
        if (rulesJson == null || rulesJson.trim().isEmpty()) return Collections.emptyList();
        ArrayList<String> scripts = new ArrayList<>();
        try {
            String value = rulesJson.trim();
            JSONArray rules = value.startsWith("[") ? new JSONArray(value)
                    : new JSONObject(value).optJSONArray("rules");
            if (rules == null) return scripts;
            String pageHost = URI.create(pageUrl).getHost();
            if (pageHost == null) return scripts;
            for (int i=0; i<rules.length() && scripts.size()<MAX_RULE_SCRIPTS; i++) {
                JSONObject rule = rules.optJSONObject(i);
                if (rule == null || !hostMatches(rule.optJSONArray("hosts"), pageHost)) continue;
                JSONArray values = rule.optJSONArray("script");
                if (values == null) continue;
                for (int n=0; n<values.length() && scripts.size()<MAX_RULE_SCRIPTS; n++) {
                    String script = values.optString(n, "").trim();
                    if (!script.isEmpty() && script.length()<=MAX_SCRIPT_CHARS)
                        scripts.add(script);
                }
            }
        } catch (Exception ignored) { }
        if (clickScript != null && !clickScript.trim().isEmpty()
                && clickScript.length() <= MAX_SCRIPT_CHARS && scripts.size() < MAX_RULE_SCRIPTS)
            scripts.add(clickScript.trim());
        return scripts;
    }

    private static boolean hostMatches(JSONArray patterns, String host) {
        if (patterns == null) return false;
        String normalized = host.toLowerCase(java.util.Locale.ROOT);
        for (int i=0; i<patterns.length() && i<32; i++) {
            String pattern = patterns.optString(i, "").trim().toLowerCase(java.util.Locale.ROOT);
            if ("*".equals(pattern) || normalized.equals(pattern)
                    || normalized.endsWith("."+pattern)
                    || (pattern.startsWith("*.") && (normalized.equals(pattern.substring(2))
                    || normalized.endsWith(pattern.substring(1))))) return true;
            try {
                if (java.util.regex.Pattern.compile(pattern,
                        java.util.regex.Pattern.CASE_INSENSITIVE).matcher(normalized).find()) return true;
            } catch (java.util.regex.PatternSyntaxException ignored) { }
        }
        return false;
    }

    /** Runs the same rule-based WebView capture directly on a JAR parser's returned page. */
    public static VodSpiderParserResolver.Resolved resolveDirectPage(Context context,
            String pageUrl, Map<String,String> requestHeaders, String rulesJson,
            String clickScript, int timeoutSeconds) throws Exception {
        return resolve(context,DIRECT_PAGE_TARGET,pageUrl,requestHeaders,rulesJson,
                clickScript,timeoutSeconds);
    }

    private static String buildTargetUrl(String parserUrl, String pageUrl) throws Exception {
        if (DIRECT_PAGE_TARGET.equals(parserUrl)) {
            if (!isHttp(pageUrl)) throw new IllegalArgumentException("direct sniff page must be HTTP(S)");
            return pageUrl.trim();
        }
        if (!isHttpTemplate(parserUrl) || !isHttp(pageUrl))
            throw new IllegalArgumentException("type-0 parser and page must be HTTP(S)");
        String base = parserUrl.trim();
        String page = pageUrl.trim();
        String target;
        if (base.contains("{url}")) target = base.replace("{url}", page);
        else if (base.contains("%s")) target = base.replace("%s", page);
        else target = base + page;
        if (!isHttp(target)) throw new IllegalArgumentException("invalid type-0 WebView target URL");
        return target;
    }

    private static Map<String,String> safeHeaders(Map<String,String> source) {
        LinkedHashMap<String,String> result = new LinkedHashMap<>();
        if (source != null) for (Map.Entry<String,String> entry : source.entrySet()) {
            if (entry != null && entry.getKey()!=null && entry.getValue()!=null
                    && validHeader(entry.getKey(), entry.getValue())
                    && !isTransportHeader(entry.getKey()))
                putHeader(result, entry.getKey().trim(), entry.getValue().trim());
        }
        return result;
    }

    private static String headerValue(Map<String,String> headers, String wanted) {
        if (headers == null) return "";
        for (Map.Entry<String,String> entry : headers.entrySet())
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(wanted)
                    && entry.getValue() != null) return entry.getValue();
        return "";
    }

    private static void putHeader(Map<String,String> target, String name, String value) {
        String previous = null;
        for (String existing : target.keySet())
            if (existing.equalsIgnoreCase(name)) { previous=existing; break; }
        if (previous != null) target.remove(previous);
        target.put(name, value);
    }

    private static boolean isTransportHeader(String name) {
        return name.equalsIgnoreCase("Host") || name.equalsIgnoreCase("Content-Length")
                || name.equalsIgnoreCase("Transfer-Encoding")
                || name.equalsIgnoreCase("Connection");
    }

    private static boolean validHeader(String name, String value) {
        return name != null && value != null && !name.trim().isEmpty()
                && name.length()<=128 && value.length()<=4096
                && name.matches("[-A-Za-z0-9!#$%&'*+.^_|~]+")
                && !hasControl(name) && !hasControl(value);
    }
    private static boolean hasControl(String value) {
        for (int i=0;i<value.length();i++) if (Character.isISOControl(value.charAt(i))) return true;
        return false;
    }
    private static boolean isHttpTemplate(String value) {
        if (value == null) return false;
        return isHttp(value.replace("{url}", "placeholder").replace("%s", "placeholder"));
    }

    private static boolean isHttp(String value) {
        try {
            URI uri=URI.create(value.trim());
            String scheme=uri.getScheme();
            return uri.getHost()!=null && uri.getUserInfo()==null
                    && ("http".equalsIgnoreCase(scheme)||"https".equalsIgnoreCase(scheme));
        } catch (RuntimeException invalid) { return false; }
    }
}
