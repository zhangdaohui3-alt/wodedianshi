/*
 * Copyright (C) OpenAI contributors.
 * Bili XML parsing and rendering are based on Bilibili DanmakuFlameMaster,
 * Copyright (C) 2013 Chen Hui, Apache License 2.0.
 */
package com.wodedianshi.tv;

import android.content.Context;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.util.TypedValue;
import android.widget.FrameLayout;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONObject;

import javax.xml.parsers.SAXParserFactory;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.DefaultHandler;

import master.flame.danmaku.controller.DrawHandler;
import master.flame.danmaku.danmaku.model.BaseDanmaku;
import master.flame.danmaku.danmaku.model.IDanmakus;
import master.flame.danmaku.danmaku.model.android.DanmakuContext;
import master.flame.danmaku.danmaku.model.android.Danmakus;
import master.flame.danmaku.danmaku.parser.BaseDanmakuParser;
import master.flame.danmaku.ui.widget.DanmakuView;

/**
 * Small lifecycle adapter around the mature DFM renderer. Network loading is
 * bounded and cancellable; DFM parsing/rendering never runs on the UI thread.
 */
final class VodDanmakuController {
    private static final int MAX_XML_BYTES = 4 * 1024 * 1024;
    private static final int MAX_DANMAKU_ITEMS = 20000;
    private static final float MIN_TEXT_SIZE_PX = 8f;
    private static final float MAX_TEXT_SIZE_PX = 48f;
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService loader = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "VOD-danmaku-loader");
        thread.setDaemon(true);
        return thread;
    });
    private final OkHttpClient http = new OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build();
    private final ArrayList<VodSpiderProtocol.DanmakuSource> sources = new ArrayList<>();
    private FrameLayout container;
    private DanmakuView view;
    private volatile okhttp3.Call activeCall;
    private long generation;
    private long startPositionMs;
    private int sourceIndex;
    private boolean shouldPlay = true;
    private boolean released;
    private boolean liveEnabled;
    private boolean liveFailed;
    private DanmakuContext danmakuContext;
    private AutoCloseable liveSubscription;
    private final AtomicInteger pendingLiveEvents = new AtomicInteger();
    private final ArrayDeque<JSONObject> pendingLiveItems = new ArrayDeque<>();

    VodDanmakuController(Context context) {
        this.context = context.getApplicationContext();
    }

    void start(FrameLayout target, List<VodSpiderProtocol.DanmakuSource> values,
               Map<String, String> headers, long positionMs) {
        start(target, values, headers, positionMs, false);
    }

    void start(FrameLayout target, List<VodSpiderProtocol.DanmakuSource> values,
               Map<String, String> headers, long positionMs, boolean enableLive) {
        releaseCurrent();
        if (target == null) return;
        container = target;
        liveEnabled = enableLive;
        liveFailed = false;
        startPositionMs = Math.max(0L, positionMs);
        sources.clear();
        for (VodSpiderProtocol.DanmakuSource source : values == null
                ? java.util.Collections.<VodSpiderProtocol.DanmakuSource>emptyList() : values) {
            if (source != null && SourceSelectionPolicy.isHttpUrl(source.url))
                sources.add(source);
        }
        released = false;
        shouldPlay = true;
        sourceIndex = 0;
        final long owner = ++generation;
        view = new DanmakuView(context);
        view.setBackgroundColor(Color.TRANSPARENT);
        view.setFocusable(false);
        view.setFocusableInTouchMode(false);
        view.setClickable(false);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        view.showFPS(false);
        view.enableDanmakuDrawingCache(true);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER);
        // Player and VLC output occupy slots 0 and 1. Put the transparent
        // overlay immediately above video, below playback controls and dialogs.
        target.addView(view, Math.min(2, target.getChildCount()), params);
        Map<String,String> baseHeaders = headers == null ? java.util.Collections.emptyMap()
                : new java.util.LinkedHashMap<>(headers);
        if (sources.isEmpty()) {
            if (liveEnabled) prepareLive(owner);
            else releaseCurrent();
        } else {
            loadNext(owner, baseHeaders);
        }
    }

    private void loadNext(long owner, Map<String, String> headers) {
        if (released || owner != generation || sourceIndex >= sources.size()) {
            if (view != null && sourceIndex >= sources.size()) {
                if (liveEnabled) {
                    if (view.isPrepared()) {
                        view.start(startPositionMs);
                        drainPendingLive();
                        if (!shouldPlay) view.pause();
                    } else {
                        prepareLive(owner);
                    }
                } else {
                    view.setVisibility(View.GONE);
                }
            }
            return;
        }
        final VodSpiderProtocol.DanmakuSource source = sources.get(sourceIndex++);
        final String url = source.url;
        final Map<String,String> requestHeaders = new java.util.LinkedHashMap<>(headers);
        if (source.headers != null) requestHeaders.putAll(source.headers);
        try {
            loader.execute(() -> {
            byte[] xml = null;
            okhttp3.Call call = null;
            try {
                Request.Builder request = new Request.Builder().url(url).get();
                for (Map.Entry<String, String> header : requestHeaders.entrySet()) {
                    String name = header.getKey(), value = header.getValue();
                    if (name != null && value != null && !name.trim().isEmpty()
                            && name.indexOf('\n') < 0 && name.indexOf('\r') < 0
                            && value.indexOf('\n') < 0 && value.indexOf('\r') < 0) {
                        request.header(name, value);
                    }
                }
                call = http.newCall(request.build());
                if (released || owner != generation) {
                    call.cancel();
                    return;
                }
                activeCall = call;
                // Close the race where release() runs between the first check and publication.
                if (released || owner != generation) {
                    if (activeCall == call) activeCall = null;
                    call.cancel();
                    return;
                }
                try (Response response = call.execute()) {
                    if (!response.isSuccessful()) throw new java.io.IOException(
                            "danmaku HTTP " + response.code());
                    ResponseBody body = response.body();
                    if (body == null) throw new java.io.IOException("empty danmaku response");
                    try (InputStream input = body.byteStream();
                         ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                        byte[] buffer = new byte[8192];
                        int count, total = 0;
                        while ((count = input.read(buffer)) != -1) {
                            total += count;
                            if (total > MAX_XML_BYTES)
                                throw new java.io.IOException("danmaku XML exceeds size limit");
                            output.write(buffer, 0, count);
                        }
                        xml = output.toByteArray();
                    }
                }
            } catch (Exception ignored) {
                // One bad danmaku endpoint must not affect video playback.
            } finally {
                if (activeCall == call) activeCall = null;
            }
            final byte[] result = xml;
            main.post(() -> {
                if (released || owner != generation || view == null) return;
                if (result == null || result.length == 0) {
                    loadNext(owner, headers);
                    return;
                }
                prepare(result, owner, headers);
            });
            });
        } catch (java.util.concurrent.RejectedExecutionException stopped) {
            // Playback teardown may shut down the loader while a late source fallback is queued.
        }
    }

    private void prepare(byte[] xml, long owner, Map<String, String> headers) {
        BiliXmlParser parser = new BiliXmlParser(xml);
        DanmakuContext config = createContext();
        danmakuContext = config;
        view.setCallback(new DrawHandler.Callback() {
            @Override public void updateTimer(master.flame.danmaku.danmaku.model.DanmakuTimer timer) {}
            @Override public void drawingFinished() {}
            @Override public void danmakuShown(BaseDanmaku danmaku) {}
            @Override public void prepared() {
                main.post(() -> {
                    if (released || owner != generation || view == null) return;
                    if (parser.parsedCount == 0 && sourceIndex < sources.size()) {
                        view.stop();
                        loadNext(owner, headers);
                        return;
                    }
                    if (parser.parsedCount == 0 && !liveEnabled) {
                        view.stop();
                        loadNext(owner, headers);
                        return;
                    }
                    view.start(startPositionMs);
                    drainPendingLive();
                    if (!shouldPlay) view.pause();
                });
            }
        });
        view.prepare(parser, config);
    }

    private DanmakuContext createContext() {
        return DanmakuContext.create()
                .setScrollSpeedFactor(1.15f)
                .setMaximumVisibleSizeInScreen(28)
                .setDanmakuMargin(4);
    }

    private void prepareLive(long owner) {
        if (released || owner != generation || view == null || view.isPrepared()) return;
        danmakuContext = createContext();
        BaseDanmakuParser empty = new BaseDanmakuParser() {
            @Override protected Danmakus parse() {
                return new Danmakus(IDanmakus.ST_BY_TIME, false, mContext.getBaseComparator());
            }
        };
        view.setCallback(new DrawHandler.Callback() {
            @Override public void updateTimer(master.flame.danmaku.danmaku.model.DanmakuTimer timer) {}
            @Override public void drawingFinished() {}
            @Override public void danmakuShown(BaseDanmaku danmaku) {}
            @Override public void prepared() {
                main.post(() -> {
                    if (released || owner != generation || view == null) return;
                    view.start(startPositionMs);
                    drainPendingLive();
                    if (!shouldPlay) view.pause();
                });
            }
        });
        view.prepare(empty, danmakuContext);
    }

    /** Receives the documented CatVod emit(JSONObject) event without blocking the Spider thread. */
    void acceptLive(JSONObject event) {
        if (event == null || released || !liveEnabled || liveFailed) return;
        String state = event.optString("state", "").trim().toLowerCase(java.util.Locale.ROOT);
        if (!state.isEmpty()) {
            if ("error".equals(state)) {
                liveFailed = true;
                main.post(this::closeLiveSubscription);
            }
            return; // ready/retrying are lifecycle states, not visible comments.
        }
        String text = event.optString("text", "").trim();
        if (text.isEmpty()) return;
        if (text.length() > 4096) text = text.substring(0, 4096);
        if (pendingLiveEvents.incrementAndGet() > 256) {
            pendingLiveEvents.decrementAndGet();
            return;
        }
        final JSONObject copied;
        try {
            copied = new JSONObject(event.toString());
            copied.put("text", text);
        } catch (org.json.JSONException malformed) {
            pendingLiveEvents.decrementAndGet();
            return;
        }
        main.post(() -> {
            boolean retained = false;
            try {
                if (released || !liveEnabled || view == null || danmakuContext == null) return;
                if (!view.isPrepared()) {
                    synchronized (pendingLiveItems) {
                        if (pendingLiveItems.size() < 256) {
                            pendingLiveItems.addLast(copied);
                            retained = true;
                        }
                    }
                    return;
                }
                renderLive(copied);
            } finally {
                if (!retained) pendingLiveEvents.decrementAndGet();
            }
        });
    }

    private void drainPendingLive() {
        while (true) {
            JSONObject next;
            synchronized (pendingLiveItems) { next = pendingLiveItems.pollFirst(); }
            if (next == null) return;
            try {
                if (!released && liveEnabled && view != null && view.isPrepared()) renderLive(next);
            } finally {
                pendingLiveEvents.decrementAndGet();
            }
        }
    }

    private void renderLive(JSONObject event) {
        if (event == null || released || view == null || !view.isPrepared()
                || danmakuContext == null) return;
        String content = event.optString("text", "").trim();
        if (content.isEmpty()) return;
        int color = Math.max(0, Math.min(0xFFFFFF, event.optInt("color", 0xFFFFFF)));
        int sizeSp = Math.max(0, Math.min(96, event.optInt("size", 0)));
        int type;
        switch (event.optInt("type", 1)) {
            case 4: type = BaseDanmaku.TYPE_FIX_BOTTOM; break;
            case 5: type = BaseDanmaku.TYPE_FIX_TOP; break;
            case 6: type = BaseDanmaku.TYPE_SCROLL_LR; break;
            case 1:
            default: type = BaseDanmaku.TYPE_SCROLL_RL; break;
        }
        BaseDanmaku item = danmakuContext.mDanmakuFactory.createDanmaku(type, danmakuContext);
        if (item == null) return;
        item.text = content;
        item.padding = 5;
        item.priority = 1;
        item.isLive = true;
        item.setTime(view.getCurrentTime() + 500L);
        float requested = sizeSp == 0 ? 25f
                : TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sizeSp,
                        context.getResources().getDisplayMetrics());
        item.textSize = Math.max(MIN_TEXT_SIZE_PX, Math.min(MAX_TEXT_SIZE_PX, requested));
        item.textColor = Color.rgb((color >> 16) & 255, (color >> 8) & 255, color & 255);
        item.textShadowColor = Color.BLACK;
        view.addDanmaku(item);
    }

    synchronized void setLiveSubscription(AutoCloseable subscription) {
        if (released || liveFailed) {
            closeQuietly(subscription);
            return;
        }
        closeLiveSubscription();
        liveSubscription = subscription;
    }

    private synchronized void closeLiveSubscription() {
        AutoCloseable subscription = liveSubscription;
        liveSubscription = null;
        if (subscription != null) {
            Thread closer = new Thread(() -> closeQuietly(subscription), "VOD-danmaku-subscription-close");
            closer.setDaemon(true);
            closer.start();
        }
    }

    private static void closeQuietly(AutoCloseable value) {
        if (value == null) return;
        try { value.close(); } catch (Exception ignored) { }
    }

    void pause() {
        shouldPlay = false;
        if (view != null && view.isPrepared() && !view.isPaused()) view.pause();
    }

    void resume() {
        shouldPlay = true;
        if (view != null && view.isPrepared() && view.isPaused()) view.resume();
    }

    void seek(long positionMs) {
        startPositionMs = Math.max(0L, positionMs);
        if (view != null && view.isPrepared()) view.seekTo(startPositionMs);
    }

    void release() {
        releaseCurrent();
        loader.shutdownNow();
    }

    private void releaseCurrent() {
        released = true;
        liveEnabled = false;
        closeLiveSubscription();
        danmakuContext = null;
        generation++;
        okhttp3.Call call = activeCall;
        activeCall = null;
        if (call != null) call.cancel();
        DanmakuView old = view;
        view = null;
        FrameLayout parent = container;
        container = null;
        if (parent != null && old != null) parent.removeView(old);
        if (old != null) {
            Thread cleanup = new Thread(old::release, "VOD-danmaku-release");
            cleanup.setDaemon(true);
            cleanup.start();
        }
        sources.clear();
        synchronized (pendingLiveItems) {
            while (!pendingLiveItems.isEmpty()) {
                pendingLiveItems.removeFirst();
                pendingLiveEvents.decrementAndGet();
            }
        }
        sourceIndex = 0;
    }

    /** Bilibili XML format subset: scroll, top-fixed and bottom-fixed comments. */
    private static final class BiliXmlParser extends BaseDanmakuParser {
        private final byte[] xml;
        volatile int parsedCount;
        BiliXmlParser(byte[] xml) { this.xml = xml; }

        private static void setFeature(SAXParserFactory factory, String name, boolean value) {
            try { factory.setFeature(name, value); } catch (Exception ignored) { }
        }

        @Override protected Danmakus parse() {
            Danmakus result = new Danmakus(IDanmakus.ST_BY_TIME, false,
                    mContext.getBaseComparator());
            try {
                SAXParserFactory factory = SAXParserFactory.newInstance();
                factory.setNamespaceAware(false);
                // Treat provider XML as untrusted input: no DTD, external entities or external fetches.
                setFeature(factory, javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true);
                setFeature(factory, "http://apache.org/xml/features/disallow-doctype-decl", true);
                setFeature(factory, "http://xml.org/sax/features/external-general-entities", false);
                setFeature(factory, "http://xml.org/sax/features/external-parameter-entities", false);
                setFeature(factory, "http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
                XMLReader reader = factory.newSAXParser().getXMLReader();
                reader.setContentHandler(new DefaultHandler() {
                    private BaseDanmaku current;
                    private StringBuilder text;
                    @Override public void startElement(String uri, String localName, String qName,
                                                       Attributes attributes) {
                        if (!"d".equalsIgnoreCase(localName.isEmpty() ? qName : localName)) return;
                        String p = attributes.getValue("p");
                        if (p == null) return;
                        String[] fields = p.split(",");
                        if (fields.length < 4) return;
                        try {
                            if (parsedCount >= MAX_DANMAKU_ITEMS) return;
                            int type = Integer.parseInt(fields[1]);
                            if (type != BaseDanmaku.TYPE_SCROLL_RL
                                    && type != BaseDanmaku.TYPE_SCROLL_LR
                                    && type != BaseDanmaku.TYPE_FIX_TOP
                                    && type != BaseDanmaku.TYPE_FIX_BOTTOM) return;
                            current = mContext.mDanmakuFactory.createDanmaku(type, mContext);
                            if (current == null) return;
                            current.setTime((long) (Double.parseDouble(fields[0]) * 1000d));
                            float requestedSize = Float.parseFloat(fields[2]) * (mDispDensity - 0.6f);
                            current.textSize = Math.max(MIN_TEXT_SIZE_PX,
                                    Math.min(MAX_TEXT_SIZE_PX, requestedSize));
                            current.textColor = (int) (Long.parseLong(fields[3]) & 0xffffffffL);
                            current.textShadowColor = current.textColor <= Color.BLACK
                                    ? Color.WHITE : Color.BLACK;
                            text = new StringBuilder();
                        } catch (RuntimeException malformed) {
                            current = null;
                            text = null;
                        }
                    }
                    @Override public void characters(char[] chars, int start, int length) {
                        if (current != null && text != null && text.length() < 2048)
                            text.append(chars, start, Math.min(length, 2048 - text.length()));
                    }
                    @Override public void endElement(String uri, String localName, String qName) {
                        if (!"d".equalsIgnoreCase(localName.isEmpty() ? qName : localName)
                                || current == null || text == null || current.duration == null) return;
                        master.flame.danmaku.danmaku.util.DanmakuUtils.fillText(current, text.toString());
                        current.setTimer(mTimer);
                        current.flags = mContext.mGlobalFlagValues;
                        result.addItem(current);
                        parsedCount++;
                        current = null;
                        text = null;
                    }
                });
                InputSource input = new InputSource(new ByteArrayInputStream(xml));
                reader.parse(input);
            } catch (Exception ignored) {
                // Malformed provider XML is treated as an unavailable optional track.
            }
            return result;
        }
    }
}
