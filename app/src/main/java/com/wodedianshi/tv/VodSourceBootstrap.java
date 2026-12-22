package com.wodedianshi.tv;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/**
 * Seeds script-free domestic CMS catalogue providers from maintained public
 * TVBox source indexes. Remote Spider/JAR/JS entries are deliberately ignored.
 */
public final class VodSourceBootstrap {
    private static final Object LOCK = new Object();
    private static final String PREFS = "mytv";
    private static final String LAST_ATTEMPT_KEY = "vod_builtin_sources_last_attempt";
    private static final String LAST_CHANGE_KEY = "vod_builtin_sources_last_change";
    private static final long RETRY_INTERVAL_MS = 12L * 60L * 60L * 1000L;
    private static final int MAX_CANDIDATES = 32;

    private static final String[] FEEDS = {
            "https://raw.githubusercontent.com/JianghaoPi/my-tvbox-sources/main/output/aggregate.json",
            "https://fastly.jsdelivr.net/gh/fswws/tvbox-source@main/vod/dom_1.json"
    };

    public interface Fetcher {
        String get(String url) throws Exception;
    }

    private VodSourceBootstrap() {}

    /** Imports candidates once per retry window; existing user choices are preserved by merge(). */
    public static int ensureLoaded(Context context, Fetcher fetcher) {
        if (context == null || fetcher == null) return 0;
        synchronized (LOCK) {
            Context app = context.getApplicationContext();
            SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            long now = System.currentTimeMillis();
            long lastAttempt = prefs.getLong(LAST_ATTEMPT_KEY, 0L);
            if (lastAttempt > 0L && now - lastAttempt < RETRY_INTERVAL_MS) return 0;
            // Write before network I/O so simultaneous category requests cannot fan out.
            prefs.edit().putLong(LAST_ATTEMPT_KEY, now).apply();

            LinkedHashMap<String, VodSourceDefinition> candidates = new LinkedHashMap<>();
            for (String feed : FEEDS) {
                if (candidates.size() >= MAX_CANDIDATES) break;
                try {
                    String payload = fetcher.get(feed);
                    for (VodSourceDefinition source : parseSupportedSources(payload)) {
                        if (source == null || candidates.size() >= MAX_CANDIDATES) continue;
                        candidates.putIfAbsent(source.id, source);
                    }
                } catch (Exception ignored) {
                    // One community index failing must not block the remaining fallback.
                }
            }
            if (candidates.isEmpty()) return 0;
            int added = VodSourceRegistryStore.merge(app, new ArrayList<>(candidates.values()));
            if (added >= 0 && (added > 0 || prefs.getLong(LAST_CHANGE_KEY, 0L) == 0L))
                prefs.edit().putLong(LAST_CHANGE_KEY, now).apply();
            return Math.max(0, added);
        }
    }

    /** Time when the built-in source set last changed; older category caches must be refreshed. */
    public static long lastChangedAt(Context context) {
        if (context == null) return 0L;
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getLong(LAST_CHANGE_KEY, 0L);
    }

    /** Pure parser seam: only searchable CMS JSON/XML providers are eligible for built-in import. */
    static List<VodSourceDefinition> parseSupportedSources(String payload) {
        LinkedHashMap<String, VodSourceDefinition> result = new LinkedHashMap<>();
        VodSourceImportParser.Result parsed = VodSourceImportParser.parse(payload);
        for (VodSourceDefinition source : parsed.sources) {
            if (source == null || !source.enabled
                    || (source.kind != VodSourceDefinition.Kind.CMS_JSON
                    && source.kind != VodSourceDefinition.Kind.CMS_XML)
                    || isClearlyAdultSource(source)) continue;
            VodSourceDefinition builtin = source.withOrigin(VodSourceDefinition.Origin.BUILTIN);
            result.putIfAbsent(builtin.id, builtin);
        }
        return new ArrayList<>(result.values());
    }

    private static boolean isClearlyAdultSource(VodSourceDefinition source) {
        String value = (source.name + " " + source.url).toLowerCase(Locale.ROOT);
        return value.contains("porn") || value.contains("adult") || value.contains("jav")
                || value.contains("成人视频") || value.contains("成人") || value.contains("色情");
    }
}
