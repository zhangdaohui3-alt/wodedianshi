package com.wodedianshi.tv;

import com.wodedianshi.domain.epg.XmlTvProgrammeParser;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Strict adapter for the public CNTV getEpgInfoByChannelNew response.
 *
 * <p>CNTV startTime/endTime are Unix seconds. They are converted directly to
 * epoch milliseconds; Beijing time is a display/request convention, never a
 * device-timezone conversion. The requested provider channel ID is preserved
 * for the existing explicit Room TVG-ID mapping.</p>
 *
 * <p>This parses programme metadata only. CNTV EPG records do not by themselves
 * prove that a historical video URL exists or is playable.</p>
 */
public final class CntvEpgResponseParser {
    public static final int MAX_PROGRAMMES = 5000;

    private CntvEpgResponseParser() {}

    public static List<XmlTvProgrammeParser.Programme> parse(
            String response, String providerChannelId) throws JSONException {
        String channelId = clean(providerChannelId);
        if (channelId.isEmpty()) throw new IllegalArgumentException("providerChannelId is required");
        String json = unwrapJsonp(response);
        JSONObject root = new JSONObject(json);
        JSONObject data = root.optJSONObject("data");
        JSONObject channel = data == null ? null : data.optJSONObject(channelId);
        JSONArray list = channel == null ? null : channel.optJSONArray("list");
        if (list == null) throw new JSONException("CNTV response has no programme list for " + channelId);
        if (list.length() > MAX_PROGRAMMES) throw new JSONException("CNTV programme limit exceeded");

        ArrayList<XmlTvProgrammeParser.Programme> result = new ArrayList<>(list.length());
        for (int i = 0; i < list.length(); i++) {
            JSONObject item = list.optJSONObject(i);
            if (item == null) continue;
            long startSeconds = readEpochSeconds(item, "startTime");
            long endSeconds = readEpochSeconds(item, "endTime");
            String title = clean(item.optString("title", ""));
            if (startSeconds <= 0L || endSeconds <= startSeconds || title.isEmpty()) continue;
            final long startMillis;
            final long endMillis;
            try {
                startMillis = Math.multiplyExact(startSeconds, 1000L);
                endMillis = Math.multiplyExact(endSeconds, 1000L);
            } catch (ArithmeticException overflow) {
                continue;
            }
            String description = clean(item.optString("desc", item.optString("description", "")));
            result.add(XmlTvProgrammeParser.Programme.fromProvider(
                    channelId, "", title, description, startMillis, endMillis));
        }
        return Collections.unmodifiableList(result);
    }

    private static long readEpochSeconds(JSONObject item, String key) {
        Object raw = item.opt(key);
        if (raw instanceof Number) {
            double value = ((Number) raw).doubleValue();
            if (!Double.isFinite(value) || value != Math.rint(value)
                    || value <= 0d || value > Long.MAX_VALUE) return -1L;
            return ((Number) raw).longValue();
        }
        if (raw instanceof String) {
            try {
                String value = ((String) raw).trim();
                if (!value.matches("[0-9]{1,12}")) return -1L;
                return Long.parseLong(value);
            } catch (NumberFormatException ignored) {
                return -1L;
            }
        }
        return -1L;
    }

    /** Accepts plain JSON or a single JSONP callback wrapper, never executable script. */
    private static String unwrapJsonp(String response) throws JSONException {
        String value = response == null ? "" : response.trim();
        if (value.isEmpty()) throw new JSONException("Empty CNTV response");
        if (value.startsWith("{")) return value;
        int open = value.indexOf('(');
        int close = value.lastIndexOf(')');
        if (open <= 0 || close <= open || !value.substring(close + 1).trim().matches(";?")) {
            throw new JSONException("Invalid CNTV JSONP envelope");
        }
        String callback = value.substring(0, open).trim();
        if (!callback.matches("[A-Za-z_$][A-Za-z0-9_$.]*")) {
            throw new JSONException("Invalid CNTV JSONP callback");
        }
        String payload = value.substring(open + 1, close).trim();
        if (!payload.startsWith("{")) throw new JSONException("Invalid CNTV JSONP payload");
        return payload;
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
