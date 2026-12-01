package com.wodedianshi.tv.epg;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import com.wodedianshi.tv.db.EpgSourceEntity;
import com.wodedianshi.tv.db.EpgSourceStore;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.function.BooleanSupplier;

/**
 * Opens configured XMLTV sources without buffering feeds in memory.
 * Network redirects are bounded and HTTPS may never be downgraded to HTTP.
 * The returned stream owns its connection and observes cooperative cancellation.
 */
public final class EpgSourceInputFactory implements EpgXmlTvImportService.InputStreamFactory {
    private static final int CONNECT_TIMEOUT_MS = 12_000;
    private static final int READ_TIMEOUT_MS = 25_000;
    private static final int MAX_REDIRECTS = 5;
    private static final long MAX_FEED_BYTES = XmlTvIngestionParser.DEFAULT_MAX_INPUT_BYTES;

    private final ContentResolver resolver;
    private final EpgSourceEntity source;
    private final BooleanSupplier cancelled;

    public EpgSourceInputFactory(Context context, EpgSourceEntity source,
            BooleanSupplier cancelled) {
        if (context == null || source == null)
            throw new IllegalArgumentException("context and source are required");
        this.resolver = context.getApplicationContext().getContentResolver();
        this.source = source;
        this.cancelled = cancelled == null ? () -> false : cancelled;
    }

    @Override public InputStream open() throws IOException {
        checkCancelled();
        if (EpgSourceStore.TYPE_LOCAL_URI.equals(source.sourceType)) {
            Uri uri = Uri.parse(source.sourceUri);
            if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()))
                throw new IOException("本地节目单URI无效");
            InputStream input = resolver.openInputStream(uri);
            if (input == null) throw new IOException("无法打开本地节目单文件");
            return guarded(input, null);
        }
        if (!EpgSourceStore.TYPE_XMLTV_URL.equals(source.sourceType))
            throw new IOException("不支持的节目单来源类型");
        return openHttp(source.sourceUri);
    }

    private InputStream openHttp(String address) throws IOException {
        URL current = validatedUrl(address);
        boolean startedSecure = "https".equalsIgnoreCase(current.getProtocol());
        for (int redirects = 0; redirects <= MAX_REDIRECTS; redirects++) {
            checkCancelled();
            HttpURLConnection connection = (HttpURLConnection) current.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Accept", "application/xml, text/xml, */*");
            connection.setRequestProperty("Accept-Encoding", "identity");
            connection.setUseCaches(false);
            try {
                int status = connection.getResponseCode();
                if (status >= 300 && status < 400) {
                    String location = connection.getHeaderField("Location");
                    connection.disconnect();
                    if (redirects == MAX_REDIRECTS || location == null || location.trim().isEmpty())
                        throw new IOException("节目单重定向次数超限或缺少目标地址");
                    URL next = new URL(current, location);
                    next = validatedUrl(next.toExternalForm());
                    if (startedSecure && !"https".equalsIgnoreCase(next.getProtocol()))
                        throw new IOException("拒绝从HTTPS节目单降级到HTTP");
                    current = next;
                    continue;
                }
                if (status < 200 || status >= 300)
                    throw new IOException("节目单服务器返回HTTP " + status);
                long length = -1L;
                try { length = Long.parseLong(connection.getHeaderField("Content-Length")); }
                catch (NumberFormatException ignored) { /* Unknown length is bounded by the parser stream. */ }
                if (length > MAX_FEED_BYTES)
                    throw new IOException("节目单文件超过32MB限制");
                InputStream input = connection.getInputStream();
                return guarded(input, connection);
            } catch (IOException error) {
                connection.disconnect();
                throw error;
            }
        }
        throw new IOException("节目单重定向失败");
    }

    private URL validatedUrl(String address) throws IOException {
        try {
            URI uri = new URI(address).normalize();
            String scheme = uri.getScheme();
            if (uri.getHost() == null || uri.getUserInfo() != null
                    || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    || uri.getFragment() != null)
                throw new IOException("节目单URL只允许有效HTTP/HTTPS地址");
            return uri.toURL();
        } catch (java.net.URISyntaxException error) {
            throw new IOException("节目单URL格式错误", error);
        }
    }

    private InputStream guarded(InputStream input, HttpURLConnection connection) {
        return new FilterInputStream(input) {
            private boolean closed;
            @Override public int read() throws IOException {
                checkCancelled();
                return super.read();
            }
            @Override public int read(byte[] buffer, int offset, int length) throws IOException {
                checkCancelled();
                return super.read(buffer, offset, length);
            }
            @Override public void close() throws IOException {
                if (closed) return;
                closed = true;
                try { super.close(); }
                finally { if (connection != null) connection.disconnect(); }
            }
        };
    }

    private void checkCancelled() throws IOException {
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted())
            throw new java.io.InterruptedIOException("节目单导入已取消");
    }
}
