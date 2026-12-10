package com.wodedianshi.tv;

import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;

/**
 * Parses public Migu metadata/playurl JSON responses without persisting
 * temporary CDN addresses or embedding account credentials/signing secrets.
 */
public final class MiguPlayUrlResponseParser {
    private MiguPlayUrlResponseParser() {}

    /** Extracts the numeric provider program ID (pID) from a content detail response. */
    public static String parseProgramId(String response) throws JSONException {
        JSONObject root = new JSONObject(requireBody(response));
        JSONObject body = root.optJSONObject("body");
        String id = body == null ? "" : clean(body.optString("pID", ""));
        if (!id.matches("[0-9]{5,20}")) {
            throw new JSONException("Migu response has no valid provider pID");
        }
        return id;
    }

    /** Extracts a short-lived HTTPS playback URL from the documented urlInfo object. */
    public static String parsePlaybackUrl(String response) throws JSONException {
        JSONObject root = new JSONObject(requireBody(response));
        JSONObject body = root.optJSONObject("body");
        JSONObject urlInfo = body == null ? null : body.optJSONObject("urlInfo");
        String value = urlInfo == null ? "" : clean(urlInfo.optString("url", ""));
        if (!isSafeHttpsUrl(value)) {
            throw new JSONException("Migu response has no valid HTTPS playback URL");
        }
        return value;
    }

    private static String requireBody(String response) throws JSONException {
        String value = clean(response);
        if (value.isEmpty() || !value.startsWith("{")) {
            throw new JSONException("Empty or invalid Migu JSON response");
        }
        return value;
    }

    private static boolean isSafeHttpsUrl(String value) {
        try {
            URI uri = new URI(value);
            return "https".equalsIgnoreCase(uri.getScheme())
                    && uri.getHost() != null && !uri.getHost().isEmpty()
                    && uri.getUserInfo() == null
                    && (uri.getPort() == -1 || uri.getPort() == 443)
                    && uri.getRawFragment() == null;
        } catch (Exception invalid) {
            return false;
        }
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
