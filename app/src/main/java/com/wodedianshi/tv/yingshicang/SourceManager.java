package com.wodedianshi.tv.yingshicang;

import android.content.Context;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.wodedianshi.tv.VodSourceDefinition;
import com.wodedianshi.tv.VodSourceRegistryStore;

import java.util.Collections;

/**
 * YingShiCang SourceManager.save port.
 *
 * The source URL/name rules and metadata-first naming follow the upstream
 * implementation. MyTV's existing Room-backed VOD registry replaces the
 * upstream Config DAO. The caller supplies its existing bounded/decode-aware
 * metadata transport; this class never executes remote source code.
 */
public final class SourceManager {
    public interface MetadataReader {
        /** Returns decoded configuration JSON; the transport owns its timeout and byte limit. */
        String read(String url) throws Exception;
    }

    public record Saved(String name, String url, String sourceId, int addedCount) {}

    private SourceManager() {}

    public static String autoName(String url, String existingName, MetadataReader reader) {
        if (existingName != null && !existingName.trim().isEmpty()) return existingName.trim();
        if (reader != null) {
            try {
                String json = reader.read(url);
                if (json != null && !json.trim().isEmpty()) {
                    JsonObject object = JsonParser.parseString(json).getAsJsonObject();
                    String name = SourceNames.metadata(object);
                    if (!name.isEmpty()) return name;
                }
            } catch (Exception ignored) {
                // Upstream behavior: metadata failure falls back to a URL-derived name.
            }
        }
        return SourceNames.fallback(url);
    }

    public static Saved save(Context context, String name, String address,
                             String existingName, MetadataReader reader) {
        if (context == null) throw new IllegalArgumentException("context is null");
        String url = SourceInput.url(address);
        boolean automatic = name == null || name.trim().isEmpty();
        String label = automatic
                ? autoName(url, existingName, reader)
                : SourceInput.name(name, url);
        VodSourceDefinition item = VodSourceDefinition.fromUrl(url, label)
                .withOrigin(VodSourceDefinition.Origin.MANUAL);
        int added = VodSourceRegistryStore.merge(context, Collections.singletonList(item));
        if (added < 0) throw new IllegalStateException("影视源保存失败");
        return new Saved(label, url, item.id, added);
    }
}
