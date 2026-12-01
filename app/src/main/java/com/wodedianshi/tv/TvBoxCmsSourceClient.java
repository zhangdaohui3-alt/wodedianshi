package com.wodedianshi.tv;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Bounded HTTP client for data-only TVBox CMS APIs. Invoke from a worker thread. */
public final class TvBoxCmsSourceClient {
    public static final int CONNECT_TIMEOUT_MS = 3500;
    public static final int READ_TIMEOUT_MS = 5000;
    public static final int MAX_RESPONSE_BYTES = 4 * 1024 * 1024;

    public interface Transport {
        String get(String url) throws Exception;
    }

    private final Transport transport;

    public TvBoxCmsSourceClient() {
        this(TvBoxCmsSourceClient::httpGet);
    }

    public TvBoxCmsSourceClient(Transport transport) {
        if (transport == null) throw new IllegalArgumentException("transport is required");
        this.transport = transport;
    }

    public java.util.List<TvBoxCmsApiAdapter.VodItem> search(
            VodSourceDefinitionParser.Source source, String keyword, int page, int pageSize)
            throws Exception {
        requireCms(source);
        checkCancelled();
        String url = TvBoxCmsApiAdapter.buildSearchUrl(source.endpoint, keyword, page, pageSize);
        return TvBoxCmsApiAdapter.parseResponse(transport.get(url));
    }

    public java.util.List<TvBoxCmsApiAdapter.VodItem> list(
            VodSourceDefinitionParser.Source source, int page, int pageSize) throws Exception {
        requireCms(source);
        checkCancelled();
        String url = TvBoxCmsApiAdapter.buildListUrl(source.endpoint, page, pageSize);
        return TvBoxCmsApiAdapter.parseResponse(transport.get(url));
    }

    public java.util.List<TvBoxCmsApiAdapter.VodItem> detail(
            VodSourceDefinitionParser.Source source, String vodId) throws Exception {
        requireCms(source);
        checkCancelled();
        String url = TvBoxCmsApiAdapter.buildDetailUrl(source.endpoint, vodId);
        return TvBoxCmsApiAdapter.parseResponse(transport.get(url));
    }

    private static void requireCms(VodSourceDefinitionParser.Source source) {
        if (source == null || source.kind != VodSourceDefinitionParser.Kind.TVBOX_API) {
            throw new IllegalArgumentException("来源不是受支持的 TVBox CMS API");
        }
    }

    private static void checkCancelled() throws java.io.InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) {
            throw new java.io.InterruptedIOException("TVBox CMS request cancelled");
        }
    }

    private static String httpGet(String address) throws Exception {
        checkCancelled();
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("User-Agent", "MyTV-Android/4.x (VOD catalogue)");
        try {
            int status = connection.getResponseCode();
            if (status == 429) throw new java.io.IOException("CMS source rate limited (HTTP 429)");
            if (status < 200 || status >= 300) {
                throw new java.io.IOException("CMS source HTTP " + status);
            }
            try (InputStream input = connection.getInputStream();
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    checkCancelled();
                    if (output.size() + count > MAX_RESPONSE_BYTES) {
                        throw new java.io.IOException("CMS response exceeded size limit");
                    }
                    output.write(buffer, 0, count);
                }
                return new String(output.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            connection.disconnect();
        }
    }
}
