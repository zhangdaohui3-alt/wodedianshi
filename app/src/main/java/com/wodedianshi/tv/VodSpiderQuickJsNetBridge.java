package com.wodedianshi.tv;

import android.webkit.CookieManager;

import com.fongmi.quickjs.QuickJS;
import com.github.catvod.net.Net;
import com.github.catvod.net.NetSocket;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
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
    private static final ExecutorService IO = Executors.newCachedThreadPool(r -> {
        Thread thread = new Thread(r, "MyTV-QuickJS-Net");
        thread.setDaemon(true);
        return thread;
    });

    private final Net root;
    private final Map<String, Net> sessions = new ConcurrentHashMap<>();
    private final Map<String, SocketState> sockets = new ConcurrentHashMap<>();
    private volatile boolean closed;

    VodSpiderQuickJsNetBridge(String siteKey) {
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
        engine.bind("mytvNetBridgeCookieGet", args -> cookieGet(arg(args, 0), arg(args, 1))).join();
        engine.bind("mytvNetBridgeCookieSet", args -> cookieSet(arg(args, 0), arg(args, 1), arg(args, 2))).join();
        engine.bind("mytvNetSocketCreate", args -> connect(arg(args, 0), arg(args, 1), arg(args, 2))).join();
        engine.bindAsync("mytvNetSocketNext", args -> CompletableFuture.supplyAsync(
                () -> nextEvent(arg(args, 0), numberArg(args, 1, 20000)), IO)).join();
        engine.bind("mytvNetSocketSend", args -> send(arg(args, 0), args.length > 1 ? args[1] : null)).join();
        engine.bind("mytvNetSocketClose", args -> closeSocket(arg(args, 0), false)).join();
        engine.bind("mytvNetSocketCancel", args -> closeSocket(arg(args, 0), true)).join();
    }

    private String createSession() {
        ensureOpen();
        String id = UUID.randomUUID().toString();
        sessions.put(id, root.session());
        return id;
    }

    private boolean closeSession(String id) {
        Net session = sessions.remove(id);
        if (session != null) session.close();
        return session != null;
    }

    private String request(String id, String url, String options) {
        try {
            return net(id).req(url, options == null || options.isEmpty() ? "{}" : options);
        } catch (Exception failure) {
            throw new IllegalStateException("Spider HTTP request failed", failure);
        }
    }

    private String webSocket(String id, String url, String options) {
        return net(id).ws(url, options == null || options.isEmpty() ? "{}" : options);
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
        SocketState state = new SocketState();
        sockets.put(token, state);
        try {
            state.socket = owner.connect(url, options == null || options.isEmpty() ? "{}" : options,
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
                    value.put("base64", Base64.getEncoder().encodeToString((byte[]) event.content));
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
        state.closed = cancel;
        if (cancel) state.socket.cancel();
        else state.socket.close();
        return true;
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
        for (Net session : sessions.values()) session.close();
        sessions.clear();
        root.close();
    }

    private static final class SocketState {
        final LinkedBlockingDeque<String> events = new LinkedBlockingDeque<>(MAX_EVENTS);
        volatile NetSocket socket;
        volatile boolean closed;
    }
}
