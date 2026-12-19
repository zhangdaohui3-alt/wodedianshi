package com.wodedianshi.tv;

import android.content.Context;

import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;
import androidx.annotation.Keep;
import org.json.JSONObject;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * CPython 3.10 adapter for TVBox/CatVod type-3 Python Spider modules.
 *
 * One runtime instance owns one source module and its Python Spider object.
 * Python execution is serialized because CatVod Spider implementations commonly
 * keep mutable request and playback state on the instance.
 */
public final class VodSpiderPythonRuntime implements AutoCloseable {
    private static final int MAX_SOURCE_BYTES = 2 * 1024 * 1024;
    private static final Object PYTHON_LOCK = new Object();
    private static volatile boolean pythonStarted;

    private final PyObject app;
    private final PyObject spider;
    private final File sourceFile;
    private final String siteKey;
    private final String proxyEndpointUrl;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final Set<PythonObjectInputStream> activeStreams = ConcurrentHashMap.newKeySet();

    private VodSpiderPythonRuntime(Context context, VodSpiderSiteConfig site) throws Exception {
        if (context == null || site == null) throw new IllegalArgumentException("context and site are required");
        if (VodSpiderRuntimeKind.fromApi(site.api) != VodSpiderRuntimeKind.PYTHON)
            throw new IllegalArgumentException("Python Spider api must end with .py");
        sourceFile = downloadSource(context.getApplicationContext(), site);
        siteKey = site.key;
        synchronized (PYTHON_LOCK) {
            if (!Python.isStarted()) Python.start(new AndroidPlatform(context.getApplicationContext()));
            pythonStarted = true;
            app = Python.getInstance().getModule("app");
            spider = app.callAttr("create", sourceFile.getAbsolutePath(), site.key,
                    site.ext == null ? "" : site.ext, headersJson(site.headers), site.timeoutSeconds);
        }
        proxyEndpointUrl = VodSpiderJavaRuntime.registerProxyEndpoint(site.key, this::proxyResponse);
    }

    public static VodSpiderPythonRuntime open(Context context, VodSpiderSiteConfig site) throws Exception {
        return new VodSpiderPythonRuntime(context, site);
    }

    private static File downloadSource(Context context, VodSpiderSiteConfig site) throws Exception {
        if (site.api == null || !(site.api.startsWith("https://") || site.api.startsWith("http://")))
            throw new IllegalArgumentException("Python Spider api must be an HTTP(S) .py URL");
        VodSpiderHttpClient.Response response = VodSpiderHttpClient.getFollowingRedirects(
                site.api, site.headers, Math.min(15000, Math.max(1000, site.timeoutSeconds * 1000)),
                MAX_SOURCE_BYTES);
        if (response.statusCode != 200) throw new java.io.IOException(
                "Python Spider source download failed, HTTP " + response.statusCode);
        byte[] bytes = response.body;
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_SOURCE_BYTES)
            throw new java.io.IOException("Python Spider source must be 1 byte..2 MiB");
        String digest = sha256(bytes);
        File root = context.getDir("vod_python", Context.MODE_PRIVATE).getCanonicalFile();
        if (!root.exists() && !root.mkdirs()) throw new java.io.IOException("Cannot create Python Spider directory");
        File target = new File(root, digest + ".py").getCanonicalFile();
        if (!target.getParentFile().equals(root)) throw new SecurityException("Python source path escaped private directory");
        if (target.isFile() && target.length() == bytes.length) return target;
        File temp = File.createTempFile("spider-", ".part", root);
        try (FileOutputStream output = new FileOutputStream(temp)) {
            output.write(bytes);
            output.getFD().sync();
        }
        if (!temp.renameTo(target)) {
            temp.delete();
            if (!target.isFile() || target.length() != bytes.length)
                throw new java.io.IOException("Cannot install Python Spider source");
        }
        return target;
    }

    private static String sha256(byte[] value) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(value);
        StringBuilder out = new StringBuilder(digest.length * 2);
        for (byte item : digest) out.append(String.format(java.util.Locale.ROOT, "%02x", item & 0xff));
        return out.toString();
    }

    private static String headersJson(Map<String, String> headers) throws org.json.JSONException {
        org.json.JSONObject json = new org.json.JSONObject();
        if (headers != null) for (Map.Entry<String, String> entry : headers.entrySet())
            json.put(entry.getKey(), entry.getValue());
        return json.toString();
    }

    private void ensureOpen() {
        if (closed.get()) throw new IllegalStateException("Python Spider session is closed");
    }

    public synchronized String homeContent(boolean filter) {
        ensureOpen(); return app.callAttr("homeContent", spider, filter).toString();
    }
    public synchronized String homeVideoContent() {
        ensureOpen(); return app.callAttr("homeVideoContent", spider).toString();
    }
    public synchronized String categoryContent(String tid, String page, boolean filter,
                                               Map<String, String> extend) throws Exception {
        ensureOpen();
        org.json.JSONObject json = new org.json.JSONObject();
        if (extend != null) for (Map.Entry<String, String> entry : extend.entrySet())
            json.put(entry.getKey(), entry.getValue());
        return app.callAttr("categoryContent", spider, tid, page, filter, json.toString()).toString();
    }
    public synchronized String detailContent(List<String> ids) throws Exception {
        ensureOpen(); return app.callAttr("detailContent", spider, new org.json.JSONArray(ids == null
                ? Collections.emptyList() : ids).toString()).toString();
    }
    public synchronized String searchContent(String key, boolean quick, String page) {
        ensureOpen(); return app.callAttr("searchContent", spider, key, quick, page).toString();
    }
    public synchronized String playerContent(String flag, String id, List<String> vipFlags) throws Exception {
        ensureOpen(); return app.callAttr("playerContent", spider, flag, id, new org.json.JSONArray(
                vipFlags == null ? Collections.emptyList() : vipFlags).toString()).toString();
    }
    public synchronized String action(String value) {
        ensureOpen(); return app.callAttr("action", spider, value).toString();
    }
    public synchronized String liveContent(String url) {
        ensureOpen(); return app.callAttr("liveContent", spider, url).toString();
    }
    public synchronized boolean manualVideoCheck() {
        ensureOpen(); return app.callAttr("manualVideoCheck", spider).toBoolean();
    }
    public synchronized boolean isVideoFormat(String url) {
        ensureOpen(); return app.callAttr("isVideoFormat", spider, url).toBoolean();
    }

    public synchronized VodSpiderProxyResponse proxyResponse(Map<String, String> params) throws Exception {
        ensureOpen();
        org.json.JSONObject json = new org.json.JSONObject();
        if (params != null) for (Map.Entry<String, String> entry : params.entrySet())
            json.put(entry.getKey(), entry.getValue());
        List<PyObject> tuple = app.callAttr("proxy", spider, json.toString()).asList();
        if (tuple.size() < 3 || tuple.size() > 5) throw new IllegalArgumentException("Invalid Python proxy tuple");
        int status = tuple.get(0).toInt();
        String mime = tuple.get(1).toJava(String.class);
        PyObject rawObject = tuple.get(2);
        boolean isStream = tuple.size() == 5 && tuple.get(4).toBoolean();
        InputStream body;
        if (isStream) {
            PythonObjectInputStream stream = new PythonObjectInputStream(rawObject, activeStreams::remove);
            activeStreams.add(stream);
            body = stream;
        } else {
            Object raw = rawObject.toJava(Object.class);
            if (raw instanceof InputStream) body = (InputStream) raw;
            else if (raw instanceof byte[]) body = new ByteArrayInputStream((byte[]) raw);
            else if (raw instanceof String) body = new ByteArrayInputStream(((String) raw).getBytes(StandardCharsets.UTF_8));
            else throw new IllegalArgumentException("Python proxy body must be text, bytes or a readable/closable stream");
        }
        try {
            Map<String, String> headers = new LinkedHashMap<>();
            if (tuple.size() >= 4 && tuple.get(3) != null) {
                for (Map.Entry<PyObject, PyObject> entry : tuple.get(3).asMap().entrySet())
                    headers.put(entry.getKey().toJava(String.class), entry.getValue().toJava(String.class));
            }
            return VodSpiderProxyResponse.from(new Object[]{status, mime, body, headers});
        } catch (Exception | Error failure) {
            // The Python response is already open. If header conversion or response
            // validation fails, return ownership immediately instead of leaking it
            // in activeStreams until the entire Spider session is destroyed.
            try {
                body.close();
            } catch (java.io.IOException closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
    }

    /** Adapts a Python file-like response to the player-owned Java stream contract. */
    private static final class PythonObjectInputStream extends InputStream {
        private final PyObject source;
        private final java.util.function.Consumer<PythonObjectInputStream> onClose;
        private final AtomicBoolean closed = new AtomicBoolean(false);
        private volatile boolean eof;

        PythonObjectInputStream(PyObject source, java.util.function.Consumer<PythonObjectInputStream> onClose) {
            this.source = source;
            this.onClose = onClose;
        }

        @Override public int read() throws java.io.IOException {
            byte[] one = new byte[1];
            int count = read(one, 0, 1);
            return count < 0 ? -1 : one[0] & 0xff;
        }

        @Override public int read(byte[] buffer, int offset, int length)
                throws java.io.IOException {
            if (buffer == null) throw new NullPointerException("buffer");
            if (offset < 0 || length < 0 || length > buffer.length - offset)
                throw new IndexOutOfBoundsException();
            if (length == 0) return 0;
            if (closed.get() || eof) return -1;
            try {
                byte[] chunk = source.callAttr("read", length).toJava(byte[].class);
                if (chunk == null || chunk.length == 0) {
                    eof = true;
                    close();
                    return -1;
                }
                int count = Math.min(length, chunk.length);
                System.arraycopy(chunk, 0, buffer, offset, count);
                return count;
            } catch (RuntimeException failure) {
                if (closed.get()) return -1;
                throw new java.io.IOException("Python Spider stream read failed", failure);
            }
        }

        @Override public void close() throws java.io.IOException {
            if (!closed.compareAndSet(false, true)) return;
            try {
                source.callAttr("close");
            } catch (RuntimeException failure) {
                throw new java.io.IOException("Python Spider stream close failed", failure);
            } finally {
                onClose.accept(this);
            }
        }
    }

    public synchronized AutoCloseable danmaku(String episodeId, Consumer<JSONObject> emit) {
        ensureOpen();
        if (episodeId == null || episodeId.trim().isEmpty() || emit == null)
            throw new IllegalArgumentException("danmaku episode id and callback are required");
        Emitter emitter = new Emitter(emit);
        PyObject stop = app.callAttr("danmaku", spider, episodeId, emitter);
        return () -> {
            if (emitter.close()) stop.call();
        };
    }

    @Keep
    public static final class Emitter {
        private final AtomicReference<Consumer<JSONObject>> listener;
        Emitter(Consumer<JSONObject> listener) { this.listener = new AtomicReference<>(listener); }
        public void emit(String json) throws org.json.JSONException {
            Consumer<JSONObject> current = listener.get();
            if (current != null) current.accept(new JSONObject(json));
        }
        boolean close() { return listener.getAndSet(null) != null; }
    }

    @Override public synchronized void close() {
        if (!closed.compareAndSet(false, true)) return;
        try {
            // Stop outstanding media responses before destroying the Spider instance.
            for (PythonObjectInputStream stream : new ArrayList<>(activeStreams)) {
                try { stream.close(); } catch (java.io.IOException ignored) { }
            }
            activeStreams.clear();
            synchronized (PYTHON_LOCK) {
                app.callAttr("destroy", spider);
            }
        } finally {
            VodSpiderJavaRuntime.unregisterProxyEndpoint(siteKey, proxyEndpointUrl);
            // Keep the content-addressed source file: a future session may reuse it.
        }
    }
}
