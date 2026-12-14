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
import java.net.URI;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Fetches versioned JSON source manifests from GitHub; it never executes remote code. */
public final class VodSourceRegistryWorker extends Worker {
    public static final String DEFAULT_REGISTRY =
            "https://raw.githubusercontent.com/zhangdaohui3-alt/wodedianshi/main/config/vod-sources.json";
    private static final String WORK_NAME = "mytv-vod-source-registry-refresh";
    private static final int MAX_BYTES = 2 * 1024 * 1024;

    public VodSourceRegistryWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    public static void schedule(Context context) {
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build();
        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(
                VodSourceRegistryWorker.class, 24, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build();
        WorkManager.getInstance(context.getApplicationContext()).enqueueUniquePeriodicWork(
                WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request);
        SharedPreferences prefs = context.getApplicationContext().getSharedPreferences("mytv", 0);
        long lastSuccess = prefs.getLong("vod_source_registry_last_success", 0L);
        if (lastSuccess <= 0L || System.currentTimeMillis() - lastSuccess >= 24L * 60L * 60L * 1000L) {
            refreshNow(context);
        }
    }

    public static void refreshNow(Context context, String... registryUrls) {
        Data.Builder data = new Data.Builder();
        if (registryUrls != null && registryUrls.length > 0) {
            StringBuilder joined = new StringBuilder();
            for (String value : registryUrls) {
                if (value == null || value.trim().isEmpty()) continue;
                if (joined.length() > 0) joined.append('\n');
                joined.append(value.trim());
            }
            data.putString("registry_urls", joined.toString());
        }
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(VodSourceRegistryWorker.class)
                .setInputData(data.build())
                .setConstraints(new Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build();
        WorkManager.getInstance(context.getApplicationContext()).enqueueUniqueWork(
                WORK_NAME + "-one-time", ExistingWorkPolicy.KEEP, request);
    }

    @NonNull @Override public Result doWork() {
        Context context = getApplicationContext();
        SharedPreferences prefs = context.getSharedPreferences("mytv", 0);
        if (prefs.getBoolean("source_update_playback_active", false)) return Result.retry();

        String configured = getInputData().getString("registry_urls");
        if (configured == null || configured.trim().isEmpty()) {
            configured = prefs.getString("vod_source_registry_urls", DEFAULT_REGISTRY);
        }
        LinkedHashSet<String> registries = new LinkedHashSet<>();
        for (String line : configured.split("[\\r\\n,;\\t]+")) {
            String value = line.trim();
            if (!value.isEmpty()) registries.add(value);
        }

        ArrayList<VodSourceDefinition> discovered = new ArrayList<>();
        int successful = 0;
        ArrayList<String> failures = new ArrayList<>();
        for (String registry : registries) {
            if (isStopped()) return Result.retry();
            try {
                String manifest = fetchManifestCandidates(registry);
                VodSourceImportParser.Result parsed = VodSourceImportParser.parse(manifest);
                if (parsed.sources.isEmpty() && !parsed.rejected.isEmpty()) {
                    failures.add(registry + "：清单没有可识别来源");
                    continue;
                }
                discovered.addAll(parsed.sources);
                successful++;
            } catch (Exception e) {
                failures.add(registry + "：" + e.getClass().getSimpleName());
            }
        }

        // Discover public repositories daily. Search results are candidates only;
        // a candidate is merged only after its manifest passes the existing parser.
        int searchedRepositories = 0;
        int inspectedRepositories = 0;
        for (String searchUrl : SourceDiscoveryGitHubSearchPolicy.searchUrls()) {
            if (isStopped() || inspectedRepositories >= 6) break;
            try {
                List<SourceDiscoveryGitHubSearchPolicy.Candidate> candidates =
                        SourceDiscoveryGitHubSearchPolicy.parseSearchResults(fetch(searchUrl));
                searchedRepositories += candidates.size();
                for (SourceDiscoveryGitHubSearchPolicy.Candidate candidate : candidates) {
                    if (isStopped() || inspectedRepositories >= 6) break;
                    inspectedRepositories++;
                    try {
                        String manifest = fetchManifestCandidates(
                                candidate.repositoryUrl(), candidate.defaultBranch);
                        VodSourceImportParser.Result parsed = VodSourceImportParser.parse(manifest);
                        if (parsed.sources.isEmpty() && !parsed.rejected.isEmpty()) continue;
                        discovered.addAll(parsed.sources);
                        successful++;
                    } catch (Exception ignored) {
                        // A repository without a recognized manifest is not a usable source.
                    }
                }
            } catch (Exception e) {
                failures.add("GitHub 仓库搜索：" + e.getClass().getSimpleName());
            }
        }

        if (successful == 0) {
            prefs.edit().putString("vod_source_registry_status",
                    "GitHub 清单及仓库搜索暂不可用，保留上次成功的影视源").apply();
            return Result.retry();
        }
        int added = VodSourceRegistryStore.merge(context, discovered);
        prefs.edit()
                .putLong("vod_source_registry_last_success", System.currentTimeMillis())
                .putString("vod_source_registry_status",
                        "已验证 " + successful + " 份 GitHub 清单；搜索候选仓库 "
                                + searchedRepositories + " 个，本轮检查 " + inspectedRepositories
                                + " 个；发现 " + discovered.size() + " 条来源，新增 " + added + " 条"
                                + (failures.isEmpty() ? "" : "；部分清单失败，旧数据保留"))
                .apply();
        return Result.success();
    }

    private String fetchManifestCandidates(String registry) throws Exception {
        return fetchManifestCandidates(registry, null);
    }

    private String fetchManifestCandidates(String registry, String preferredBranch) throws Exception {
        VodSourceDefinition normalized = VodSourceDefinition.fromUrl(registry, "GitHub影视源清单");
        ArrayList<String> candidates = new ArrayList<>();
        if (normalized.kind == VodSourceDefinition.Kind.GITHUB_RAW) {
            candidates.add(normalized.url);
        } else if (normalized.kind == VodSourceDefinition.Kind.GITHUB_REPOSITORY) {
            URI uri = URI.create(normalized.url);
            String[] parts = uri.getPath().split("/");
            if (parts.length < 3) throw new IllegalArgumentException("GitHub repository URL invalid");
            String owner = parts[1], repository = parts[2];
            addManifestCandidates(candidates, owner, repository, preferredBranch);
            addManifestCandidates(candidates, owner, repository, "main");
            addManifestCandidates(candidates, owner, repository, "master");
        } else {
            throw new IllegalArgumentException("registry must be a GitHub raw file or repository");
        }
        Exception last = null;
        for (String candidate : candidates) {
            try {
                String body = fetch(candidate);
                String trimmed = body.trim();
                if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
                    throw new IllegalArgumentException("manifest is not JSON");
                }
                return body;
            } catch (Exception e) {
                last = e;
            }
        }
        throw last == null ? new IllegalStateException("no manifest candidates") : last;
    }

    private static void addManifestCandidates(List<String> candidates, String owner,
                                               String repository, String branch) {
        if (branch == null || branch.trim().isEmpty()) return;
        String root = "https://raw.githubusercontent.com/" + owner + "/" + repository
                + "/" + branch.trim() + "/";
        String direct = root + "vod-sources.json";
        String config = root + "config/vod-sources.json";
        if (!candidates.contains(direct)) candidates.add(direct);
        if (!candidates.contains(config)) candidates.add(config);
    }

    private String fetch(String address) throws Exception {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(address);
            if (!"https".equalsIgnoreCase(url.getProtocol())
                    || !("raw.githubusercontent.com".equalsIgnoreCase(url.getHost())
                    || "github.com".equalsIgnoreCase(url.getHost())
                    || "api.github.com".equalsIgnoreCase(url.getHost()))) {
                throw new IllegalArgumentException("only HTTPS GitHub discovery and manifests are accepted");
            }
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(6000);
            connection.setReadTimeout(10000);
            connection.setInstanceFollowRedirects(true);
            connection.setUseCaches(false);
            connection.setRequestProperty("User-Agent", "MyTV-VOD-SourceRegistry/1");
            connection.setRequestProperty("Accept", "application/json");
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) throw new java.io.IOException("HTTP " + code);
            try (InputStream input = connection.getInputStream();
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (isStopped()) throw new java.io.InterruptedIOException("worker stopped");
                    output.write(buffer, 0, count);
                    if (output.size() > MAX_BYTES) throw new java.io.IOException("manifest too large");
                }
                return output.toString("UTF-8");
            }
        } finally {
            if (connection != null) connection.disconnect();
        }
    }
}
