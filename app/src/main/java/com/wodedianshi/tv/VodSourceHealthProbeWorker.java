package com.wodedianshi.tv;

import com.wodedianshi.domain.core.recovery.ModuleRecoveryPolicy;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.TimeUnit;

/**
 * Lightweight API-health probe for configured VOD sources.
 * It never launches playback or executes provider scripts. Playback resolution
 * and output health remain driven by the real playback pipeline.
 */
public final class VodSourceHealthProbeWorker extends Worker {
    private static final String WORK_NAME = "mytv-vod-source-health-probe";
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int MAX_SOURCES_PER_RUN = 12;

    public VodSourceHealthProbeWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    public static void schedule(Context context) {
        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(
                VodSourceHealthProbeWorker.class, 1, TimeUnit.HOURS)
                .setConstraints(new Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build();
        WorkManager.getInstance(context.getApplicationContext()).enqueueUniquePeriodicWork(
                WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request);
    }

    /** Pure validation hook shared by unit tests and the worker. */
    static boolean isValidPayload(VodSourceDefinition.Kind kind, String payload) {
        if (payload == null || payload.trim().isEmpty()) return false;
        String value = payload.trim();
        try {
            if (kind == VodSourceDefinition.Kind.M3U) {
                if (!value.startsWith("#EXTM3U")) return false;
                final boolean[] found = {false};
                PlaylistParser.parseEach(value, 20000, entry -> {
                    if (entry != null && entry.url != null
                            && SourceSelectionPolicy.isHttpUrl(entry.url)) found[0] = true;
                });
                return found[0];
            }
            if (kind == VodSourceDefinition.Kind.CMS_XML) {
                if (!value.startsWith("<") || !value.contains("<list")) return false;
                CmsVodApiParser.parse(value);
                return true;
            }
            if (kind == VodSourceDefinition.Kind.CMS_JSON) {
                JSONObject root = new JSONObject(value);
                JSONObject data = root.optJSONObject("data");
                JSONObject result = root.optJSONObject("result");
                boolean hasList = root.optJSONArray("list") != null
                        || (data != null && data.optJSONArray("list") != null)
                        || (result != null && result.optJSONArray("list") != null);
                if (!hasList) return false;
                CmsVodApiParser.parse(value);
                return true;
            }
            if (kind == VodSourceDefinition.Kind.T4_HTTP) {
                JSONObject root = new JSONObject(value);
                JSONObject data = root.optJSONObject("data");
                JSONObject result = root.optJSONObject("result");
                return root.optJSONArray("list") != null
                        || root.optJSONArray("class") != null
                        || (data != null && (data.optJSONArray("list") != null
                            || data.optJSONArray("class") != null))
                        || (result != null && (result.optJSONArray("list") != null
                            || result.optJSONArray("class") != null));
            }
        } catch (Exception ignored) {
            return false;
        }
        return false;
    }

    @NonNull @Override public Result doWork() {
        Context context = getApplicationContext();
        SharedPreferences prefs = context.getSharedPreferences("mytv", 0);
        if (isStopped() || isPlaybackActive(prefs)) return Result.retry();

        VodSourceRegistryStore.RegistrySnapshot snapshot =
                VodSourceRegistryStore.readRegistry(context);
        if (!snapshot.readable) return Result.retry();
        int checked = 0;
        int failed = 0;
        long now = System.currentTimeMillis();
        int sourceCount = snapshot.sources.size();
        int startIndex = sourceCount == 0 ? 0
                : prefs.getInt("vod_source_health_probe_cursor", 0);
        if (startIndex < 0 || startIndex >= sourceCount) startIndex = 0;
        for (int offset = 0; offset < sourceCount && checked < MAX_SOURCES_PER_RUN; offset++) {
            if (isStopped() || isPlaybackActive(prefs)) return Result.retry();
            int sourceIndex = (startIndex + offset) % sourceCount;
            VodSourceDefinition source = snapshot.sources.get(sourceIndex);
            if (source == null || !source.enabled || !isProbeable(source.kind)) continue;
            long probeNow = System.currentTimeMillis();
            ModuleRecoveryPolicy.Decision recovery = VodSourceRecoveryAdapter.evaluate(
                    context, source.id,
                    VodSourceRegistryStore.loadHealth(context, source.id,
                            VodSourceRegistryStore.HealthDimension.API),
                    isPlaybackActive(prefs), probeNow);
            if (recovery.action != ModuleRecoveryPolicy.Action.RETRY_WITH_BACKOFF) continue;
            if (!VodSourceRegistryStore.canAttempt(context, source.id,
                    VodSourceRegistryStore.HealthDimension.API, probeNow)) continue;
            checked++;
            prefs.edit().putInt("vod_source_health_probe_cursor",
                    (sourceIndex + 1) % sourceCount).apply();
            HttpURLConnection connection = null;
            try {
                String address = probeUrl(source);
                URL url = new URL(address);
                if (!"http".equalsIgnoreCase(url.getProtocol())
                        && !"https".equalsIgnoreCase(url.getProtocol()))
                    throw new IllegalArgumentException("only HTTP(S) probes are accepted");
                connection = (HttpURLConnection) url.openConnection();
                connection.setConnectTimeout(4500);
                connection.setReadTimeout(6500);
                // Match the catalogue/playback HTTP clients: providers commonly redirect
                // API endpoints to a canonical host or path. A 3xx is not a source failure.
                connection.setInstanceFollowRedirects(true);
                connection.setUseCaches(false);
                connection.setRequestProperty("User-Agent",
                        source.requestHeaders.containsKey("User-Agent")
                                ? source.requestHeaders.get("User-Agent")
                                : "MyTV-VOD-HealthProbe/1");
                for (java.util.Map.Entry<String, String> header : source.requestHeaders.entrySet()) {
                    if (header.getKey() != null && header.getValue() != null
                            && !"User-Agent".equalsIgnoreCase(header.getKey()))
                        connection.setRequestProperty(header.getKey(), header.getValue());
                }
                int code = connection.getResponseCode();
                if (code < 200 || code >= 300) throw new java.io.IOException("HTTP " + code);
                String body;
                try (InputStream input = connection.getInputStream();
                     ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                    byte[] buffer = new byte[8192];
                    int count;
                    while ((count = input.read(buffer)) != -1) {
                        // Playback has priority over background discovery. Yield even
                        // in the middle of a slow response, not only between sources.
                        if (isStopped() || isPlaybackActive(prefs))
                            throw new java.io.InterruptedIOException("playback active or worker stopped");
                        output.write(buffer, 0, count);
                        if (output.size() > MAX_BYTES)
                            throw new java.io.IOException("probe response too large");
                    }
                    body = output.toString("UTF-8");
                }
                if (isStopped() || isPlaybackActive(prefs))
                    return Result.retry();
                if (!isValidPayload(source.kind, body))
                    throw new java.io.IOException("response is not a valid source catalogue");
                // Do not publish a background probe result after playback takes ownership.
                if (isStopped() || isPlaybackActive(prefs))
                    return Result.retry();
                VodSourceRegistryStore.recordHealth(context, source.id,
                        VodSourceRegistryStore.HealthDimension.API, true,
                        System.currentTimeMillis());
                VodSourceRecoveryAdapter.clearSafeMode(context, source.id);
            } catch (Exception failure) {
                if (!VodSourceFailurePolicy.shouldRecordFailure(isStopped(),
                        Thread.currentThread().isInterrupted(), isPlaybackActive(prefs)))
                    return Result.retry();
                failed++;
                VodSourceRegistryStore.recordHealth(context, source.id,
                        VodSourceRegistryStore.HealthDimension.API, false,
                        System.currentTimeMillis());
            } finally {
                if (connection != null) connection.disconnect();
            }
        }
        prefs.edit().putLong("vod_source_health_probe_last_run", now)
                .putString("vod_source_health_probe_status",
                        "已检查 " + checked + " 个影视源，失败 " + failed + " 个")
                .apply();
        return Result.success();
    }

    private static boolean isPlaybackActive(SharedPreferences prefs) {
        return SourceUpdateActivityPolicy.isPlaybackActive()
                || prefs.getBoolean("source_update_playback_active", false);
    }

    private static boolean isProbeable(VodSourceDefinition.Kind kind) {
        return kind == VodSourceDefinition.Kind.CMS_JSON
                || kind == VodSourceDefinition.Kind.CMS_XML
                || kind == VodSourceDefinition.Kind.T4_HTTP
                || kind == VodSourceDefinition.Kind.M3U;
    }

    private static String probeUrl(VodSourceDefinition source) {
        if (source.kind == VodSourceDefinition.Kind.CMS_JSON
                || source.kind == VodSourceDefinition.Kind.CMS_XML)
            return VodCmsSourceAdapter.buildCatalogueUrl(source.url, 1);
        if (source.kind == VodSourceDefinition.Kind.T4_HTTP)
            return VodT4HttpAdapter.buildHomeUrl(source.url, source.extension);
        return source.url;
    }
}
