package com.wodedianshi.tv;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Bounded HTTP adapter for the supported TVBox CMS subset.
 * Call from a worker thread; never from the Android main thread.
 */
public final class TVBoxCmsClient {
    private static final int CONNECT_TIMEOUT_MS = 8000;
    private static final int READ_TIMEOUT_MS = 12000;
    private static final int MAX_RESPONSE_BYTES = 2 * 1024 * 1024;

    public TVBoxCmsResponseParser.Page search(TVBoxConfigParser.Site site,
                                               String keyword, int page) throws IOException {
        requireSupportedSite(site);
        String requestUrl = TVBoxCmsRequestBuilder.searchUrl(site.api, keyword, page);
        return execute(site, requestUrl);
    }

    public TVBoxCmsResponseParser.Page list(TVBoxConfigParser.Site site,
                                             int page) throws IOException {
        requireSupportedSite(site);
        String requestUrl = TVBoxCmsRequestBuilder.listUrl(site.api, page);
        return execute(site, requestUrl);
    }

    private TVBoxCmsResponseParser.Page execute(TVBoxConfigParser.Site site,
                                                 String requestUrl) throws IOException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(requestUrl).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("Accept", "application/json, application/xml, text/xml, */*");
            connection.setRequestProperty("User-Agent", "MyTV/4.0");
            for (Map.Entry<String, String> header : site.headers.entrySet()) {
                String name = header.getKey();
                String value = header.getValue();
                if (name == null || value == null || name.trim().isEmpty()
                        || containsLineBreak(name) || containsLineBreak(value)) continue;
                connection.setRequestProperty(name, value);
            }

            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                throw new IOException("CMS request failed with HTTP " + status);
            }
            byte[] bytes;
            try (InputStream input = connection.getInputStream()) {
                bytes = readBounded(input, MAX_RESPONSE_BYTES);
            }
            String body = new String(bytes, StandardCharsets.UTF_8);
            if ("0".equals(site.type)) return TVBoxCmsResponseParser.parseXml(body);
            return TVBoxCmsResponseParser.parseJson(body);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static void requireSupportedSite(TVBoxConfigParser.Site site) {
        if (site == null || !TVBoxSourcePolicy.supportsCmsType(site.type)
                || !TVBoxSourcePolicy.isHttpEndpoint(site.api)) {
            throw new IllegalArgumentException("TVBox CMS site is not supported");
        }
    }

    private static boolean containsLineBreak(String value) {
        return value.indexOf('\\r') >= 0 || value.indexOf('\\n') >= 0;
    }

    private static byte[] readBounded(InputStream input, int maximumBytes) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int read;
        while ((read = input.read(buffer)) != -1) {
            total += read;
            if (total > maximumBytes) {
                throw new IOException("CMS response exceeds " + maximumBytes + " bytes");
            }
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }
}
