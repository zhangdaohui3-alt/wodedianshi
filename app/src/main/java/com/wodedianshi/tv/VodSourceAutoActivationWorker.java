package com.wodedianshi.tv;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Automatically validates newly discovered, script-free candidates and enables only
 * candidates that contain at least one China-identified item with parsed episode routes.
 * It never executes Spider/JAR/JS. Actual stream output is still validated by playback.
 */
public final class VodSourceAutoActivationWorker extends Worker {
    private static final String WORK_NAME = "mytv-vod-source-auto-activation";
    private static final String PENDING_KEY = "vod_source_auto_verify_pending_ids";
    private static final int MAX_PER_RUN = 8;
    private static final int MAX_BYTES = 2 * 1024 * 1024;

    public VodSourceAutoActivationWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    public static void schedule(Context context) {
        Context app = context.getApplicationContext();
        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(
                VodSourceAutoActivationWorker.class, 6, TimeUnit.HOURS)
                .setConstraints(new Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build();
        WorkManager.getInstance(app).enqueueUniquePeriodicWork(
                WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request);
        SharedPreferences prefs = app.getSharedPreferences("mytv", 0);
        if (!prefs.getStringSet(PENDING_KEY, java.util.Collections.<String>emptySet()).isEmpty()) {
            enqueue(app, new ArrayList<String>());
        }
    }

    /** Queue only IDs that were newly inserted by discovery; existing user-disabled sources are untouched. */
    public static java.util.UUID enqueue(Context context, List<String> sourceIds) {
        return enqueue(context, sourceIds, false);
    }

    /** A user-requested discovery runs while browsing VOD; only bounded catalogue probes are done. */
    public static java.util.UUID enqueue(Context context, List<String> sourceIds, boolean userInitiated) {
        Context app = context.getApplicationContext();
        SharedPreferences prefs = app.getSharedPreferences("mytv", 0);
        Set<String> pending = new HashSet<>(
                prefs.getStringSet(PENDING_KEY, java.util.Collections.<String>emptySet()));
        if (sourceIds != null) {
            for (String id : sourceIds) {
                if (id != null && !id.trim().isEmpty()) pending.add(id);
            }
        }
        if (pending.isEmpty()) return null;
        prefs.edit().putStringSet(PENDING_KEY, pending).apply();
        Data input = new Data.Builder()
                .putBoolean("user_initiated", userInitiated).build();
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(
                VodSourceAutoActivationWorker.class)
                .setInputData(input)
                .setConstraints(new Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build();
        WorkManager.getInstance(app).enqueueUniqueWork(
                WORK_NAME + (userInitiated ? "-manual-now" : "-now"),
                userInitiated ? ExistingWorkPolicy.REPLACE : ExistingWorkPolicy.KEEP, request);
        return request.getId();
    }

    @NonNull @Override public Result doWork() {
        Context context = getApplicationContext();
        SharedPreferences prefs = context.getSharedPreferences("mytv", 0);
        boolean userInitiated = getInputData().getBoolean("user_initiated", false);
        if (!userInitiated && isPlaybackActive(prefs)) return Result.retry();

        VodSourceRegistryStore.RegistrySnapshot snapshot =
                VodSourceRegistryStore.readRegistry(context);
        if (!snapshot.readable) {
            if (userInitiated) return Result.failure(new Data.Builder()
                    .putString("status","影视源注册表暂时无法读取，未修改现有来源。").build());
            return Result.retry();
        }

        Set<String> pending = new HashSet<>(
                prefs.getStringSet(PENDING_KEY, java.util.Collections.<String>emptySet()));
        if (pending.isEmpty()) return Result.success();

        ArrayList<String> remaining = new ArrayList<>();
        int checked = 0;
        int failures = 0;
        for (String sourceId : pending) {
            if (isStopped() || (!userInitiated && isPlaybackActive(prefs))) return Result.retry();
            VodSourceDefinition source = findSource(snapshot.sources, sourceId);
            // Missing or already-enabled sources are no longer pending. In particular,
            // this worker never re-enables a source that the user has subsequently disabled.
            if (source == null || source.enabled) continue;
            if (checked >= (userInitiated ? 4 : MAX_PER_RUN)) {
                remaining.add(sourceId);
                continue;
            }
            checked++;
            HttpURLConnection connection = null;
            try {
                String address = probeUrl(source);
                URL url = new URL(address);
                if (!"http".equalsIgnoreCase(url.getProtocol())
                        && !"https".equalsIgnoreCase(url.getProtocol())) {
                    throw new IllegalArgumentException("only HTTP(S) catalogue probes are accepted");
                }
                connection = (HttpURLConnection) url.openConnection();
                connection.setConnectTimeout(userInitiated ? 3000 : 4500);
                connection.setReadTimeout(userInitiated ? 4000 : 6500);
                connection.setInstanceFollowRedirects(true);
                connection.setUseCaches(false);
                connection.setRequestProperty("User-Agent",
                        source.requestHeaders.containsKey("User-Agent")
                                ? source.requestHeaders.get("User-Agent") : "MyTV-VOD-AutoVerify/1");
                for (java.util.Map.Entry<String, String> header : source.requestHeaders.entrySet()) {
                    if (header.getKey() != null && header.getValue() != null
                            && !"User-Agent".equalsIgnoreCase(header.getKey())) {
                        connection.setRequestProperty(header.getKey(), header.getValue());
                    }
                }
                int code = connection.getResponseCode();
                if (code < 200 || code >= 300) throw new java.io.IOException("HTTP " + code);
                String payload;
                try (InputStream input = connection.getInputStream();
                     ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                    byte[] buffer = new byte[8192];
                    int count;
                    while ((count = input.read(buffer)) != -1) {
                        if (isStopped() || (!userInitiated && isPlaybackActive(prefs)))
                            throw new java.io.InterruptedIOException("playback active or worker stopped");
                        output.write(buffer, 0, count);
                        if (output.size() > MAX_BYTES)
                            throw new java.io.IOException("catalogue response too large");
                    }
                    payload = output.toString("UTF-8");
                }
                if (!VodSourceHealthProbeWorker.isValidPayload(source.kind, payload))
                    throw new java.io.IOException("catalogue payload validation failed");
                if (!hasChinaPlayablePayload(source.kind, payload))
                    throw new java.io.IOException("no China-identified playable catalogue item");
                if (isStopped() || (!userInitiated && isPlaybackActive(prefs))) return Result.retry();
                if (!VodSourceRegistryStore.setEnabled(context, source.id, true)) {
                    remaining.add(sourceId);
                    failures++;
                    continue;
                }
                VodSourceRegistryStore.recordHealth(context, source.id,
                        VodSourceRegistryStore.HealthDimension.API, true, System.currentTimeMillis());
            } catch (Exception failure) {
                remaining.add(sourceId);
                failures++;
                VodSourceRegistryStore.recordHealth(context, source.id,
                        VodSourceRegistryStore.HealthDimension.API, false, System.currentTimeMillis());
            } finally {
                if (connection != null) connection.disconnect();
            }
        }
        String status = "自动验收 " + checked + " 个新候选；含中国地区证据且解析出剧集的来源启用 "
                + (checked - failures) + " 个；待复验 " + remaining.size()
                + " 个。此结果不代表真实视频流已播放出画面和声音。";
        prefs.edit().putStringSet(PENDING_KEY, new HashSet<>(remaining))
                .putString("vod_source_auto_verify_status", status).apply();
        return Result.success(new Data.Builder().putString("status", status)
                .putInt("checked_count", checked).putInt("enabled_count", checked - failures)
                .putInt("pending_count", remaining.size()).build());
    }

    /**
     * A successful HTTP response or an empty CMS list is not a usable Chinese VOD source.
     * Require at least one China-identified record and at least one parseable episode route.
     * M3U sources must carry an explicit Chinese VOD group and a direct HTTP(S) URL.
     */
    static boolean hasChinaPlayablePayload(VodSourceDefinition.Kind kind, String payload) {
        if (kind == null || payload == null || payload.trim().isEmpty()) return false;
        try {
            if (kind == VodSourceDefinition.Kind.M3U) {
                for (VodM3uParser.Item item : VodM3uParser.browse(payload, "", 0, 200)) {
                    if (item != null && VodRegionPolicy.isChineseM3uCategory(item.category)
                            && SourceSelectionPolicy.isHttpUrl(item.url)) return true;
                }
                return false;
            }
            CmsVodApiParser.Page page = kind == VodSourceDefinition.Kind.CMS_XML
                    ? CmsVodXmlParser.parse(payload) : CmsVodApiParser.parse(payload);
            for (CmsVodApiParser.Item item : page.items) {
                if (item == null || VodRegionPolicy.isNotVerifiedChina(item.area, item.language))
                    continue;
                if (kind == VodSourceDefinition.Kind.T4_HTTP) {
                    if (!VodT4PlaybackParser.parseEpisodes(item.playFrom, item.playUrl).isEmpty())
                        return true;
                } else if (item.parsePlaybackSources().episodeCount() > 0) {
                    return true;
                }
            }
        } catch (Exception ignored) {
            return false;
        }
        return false;
    }

    private static VodSourceDefinition findSource(
            List<VodSourceDefinition> sources, String sourceId) {
        for (VodSourceDefinition source : sources) {
            if (source != null && source.id.equals(sourceId)) return source;
        }
        return null;
    }

    private static boolean isPlaybackActive(SharedPreferences prefs) {
        return SourceUpdateActivityPolicy.isPlaybackActive()
                || prefs.getBoolean("source_update_playback_active", false);
    }

    private static String probeUrl(VodSourceDefinition source) {
        if (source.kind == VodSourceDefinition.Kind.CMS_JSON
                || source.kind == VodSourceDefinition.Kind.CMS_XML) {
            return VodCmsSourceAdapter.buildCatalogueUrl(source.url, 1);
        }
        if (source.kind == VodSourceDefinition.Kind.T4_HTTP) {
            return VodT4HttpAdapter.buildHomeUrl(source.url, source.extension);
        }
        return source.url;
    }
}
