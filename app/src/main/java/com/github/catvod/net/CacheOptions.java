package com.github.catvod.net;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** FongMi/CatVod-compatible cache policy options. */
final class CacheOptions {
    final long ttl;
    final boolean stale;
    final boolean persist;
    CacheOptions(long ttl, boolean stale, boolean persist) {
        this.ttl = ttl; this.stale = stale; this.persist = persist;
    }
    static CacheOptions from(String json) {
        JsonElement parsed;
        try { parsed = json == null || json.trim().isEmpty() ? new JsonObject() : JsonParser.parseString(json); }
        catch (RuntimeException invalid) { throw new IllegalArgumentException("Invalid cache options", invalid); }
        if (!parsed.isJsonObject()) throw new IllegalArgumentException("Cache options must be an object");
        JsonObject options = parsed.getAsJsonObject();
        for (String key : options.keySet())
            if (!"ttl".equals(key) && !"stale".equals(key) && !"persist".equals(key))
                throw new IllegalArgumentException("Invalid cache option: " + key);
        JsonElement ttl = options.get("ttl");
        if (ttl == null || !ttl.isJsonPrimitive() || !ttl.getAsJsonPrimitive().isNumber())
            throw new IllegalArgumentException("Cache ttl requires integer milliseconds");
        long value;
        try { value = ttl.getAsBigDecimal().longValueExact(); }
        catch (ArithmeticException | NumberFormatException invalid) {
            throw new IllegalArgumentException("Cache ttl requires integer milliseconds", invalid);
        }
        if (value < 0) throw new IllegalArgumentException("Cache ttl must not be negative");
        return new CacheOptions(value, flag(options, "stale", true), flag(options, "persist", false));
    }
    private static boolean flag(JsonObject options, String key, boolean fallback) {
        if (!options.has(key)) return fallback;
        JsonElement value = options.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean())
            throw new IllegalArgumentException("Cache " + key + " requires a boolean");
        return value.getAsBoolean();
    }
}
