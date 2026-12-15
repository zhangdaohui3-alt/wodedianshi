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

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Discovers reviewed manifests and disabled TVBox-style candidates; it never executes remote code. */
public final class VodSourceRegistryWorker extends Worker {
    public static final String DEFAULT_REGISTRY =
            "https://raw.githubusercontent.com/zhangdaohui3-alt/wodedianshi/feat/vod-github-intelligent-ranking-20261214/config/vod-sources.json";
    private static final String WORK_NAME = "mytv-vod-source-registry-refresh";
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int MAX_REPOSITORIES_PER_RUN = 10;
    private static final int DISCOVERY_VERSION = 3;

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
        VodSourceHealthProbeWorker.schedule(context);
        VodSourceAutoActivationWorker.schedule(context);
        SharedPreferences prefs = context.getApplicationContext().getSharedPreferences("mytv", 0);
        long lastSuccess = prefs.getLong("vod_source_registry_last_success", 0L);
        int discoveryVersion = prefs.getInt("vod_source_registry_discovery_version", 0);
        if (discoveryVersion < DISCOVERY_VERSION || lastSuccess <= 0L
                || System.currentTimeMillis() - lastSuccess >= 24L * 60L * 60L * 1000L) {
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
        enqueue(context, data.build(), WORK_NAME + "-one-time-v" + DISCOVERY_VERSION,
                ExistingWorkPolicy.KEEP);
    }

    /** User-triggered search has its own observable work ID and terminal empty-result state. */
    public static java.util.UUID refreshNowForUser(Context context) {
        Data data = new Data.Builder().putBoolean("manual_search", true).build();
        return enqueue(context, data, WORK_NAME + "-manual-v" + DISCOVERY_VERSION,
                ExistingWorkPolicy.REPLACE);
    }

    private static java.util.UUID enqueue(Context context, Data data, String uniqueName,
                                          ExistingWorkPolicy policy) {
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(VodSourceRegistryWorker.class)
                .setInputData(data)
                .setConstraints(new Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build();
        WorkManager.getInstance(context.getApplicationContext()).enqueueUniqueWork(
                uniqueName, policy, request);
        return request.getId();
    }

    @NonNull @Override public Result doWork() {
        Context context = getApplicationContext();
        SharedPreferences prefs = context.getSharedPreferences("mytv", 0);
        boolean manualSearch = getInputData().getBoolean("manual_search", false);
        // A user-requested source search must work inside the VOD panel. Scheduled
        // background discovery still yields to playback to protect streaming bandwidth.
        if (!manualSearch && (SourceUpdateActivityPolicy.isPlaybackActive()
                || prefs.getBoolean("source_update_playback_active", false))) return Result.retry();

        String configured = getInputData().getString("registry_urls");
        if (configured == null || configured.trim().isEmpty()) {
            configured = prefs.getString("vod_source_registry_urls", DEFAULT_REGISTRY);
        }
        LinkedHashSet<String> registries = new LinkedHashSet<>();
        for (String line : configured.split("[\\r\n,;\\t]+")) {
            String value = line.trim();
            if (!value.isEmpty()) registries.add(value);
        }
        if (registries.isEmpty()) return Result.success();

        ArrayList<VodSourceDefinition> discovered = new ArrayList<>();
        int successful = 0;
        ArrayList<String> failures = new ArrayList<>();
        for (String registry : registries) {
            if (isStopped() || (!manualSearch && (SourceUpdateActivityPolicy.isPlaybackActive()
                    || prefs.getBoolean("source_update_playback_active", false)))) return Result.retry();
            try {
                String manifest = fetchManifestCandidates(registry);
                VodSourceImportParser.Result parsed = VodSourceRegistryManifestPolicy.parse(manifest);
                if (!hasImportableSources(parsed)) {
                    // An empty or wholly unsupported manifest is not a successful
                    // refresh: do not advance the success timestamp or hide the
                    // fact that the configured source pool still has no entries.
                    failures.add(registry + "：清单没有可导入的影视源");
                    continue;
                }
                discovered.addAll(parsed.sources);
                successful++;
            } catch (Exception e) {
                failures.add(registry + "：" + e.getClass().getSimpleName());
            }
        }

        // Search all query families first, deduplicate the pool, then rotate a
        // bounded batch. This prevents the first query from starving later ecosystems.
        LinkedHashMap<String, SourceDiscoveryGitHubSearchPolicy.Candidate> repositoryPool =
                new LinkedHashMap<>();
        for (String searchUrl : SourceDiscoveryGitHubSearchPolicy.searchUrls()) {
            if (isStopped() || (!manualSearch && (SourceUpdateActivityPolicy.isPlaybackActive()
                    || prefs.getBoolean("source_update_playback_active", false)))) return Result.retry();
            try {
                List<SourceDiscoveryGitHubSearchPolicy.Candidate> candidates =
                        SourceDiscoveryGitHubSearchPolicy.parseSearchResults(fetch(searchUrl));
                for (SourceDiscoveryGitHubSearchPolicy.Candidate candidate : candidates) {
                    String key = candidate.repositoryUrl().toLowerCase(java.util.Locale.ROOT);
                    repositoryPool.putIfAbsent(key, candidate);
                }
            } catch (Exception e) {
                failures.add("GitHub 仓库搜索：" + e.getClass().getSimpleName());
            }
        }
        int searchedRepositories = repositoryPool.size();
        String priorCursor = prefs.getString("vod_source_registry_repo_cursor", "");
        SourceDiscoveryGitHubSearchPolicy.Batch repositoryBatch =
                SourceDiscoveryGitHubSearchPolicy.selectBatch(
                        new ArrayList<>(repositoryPool.values()), priorCursor,
                        MAX_REPOSITORIES_PER_RUN);
        int inspectedRepositories = 0;
        LinkedHashMap<String, VodSourceDefinition> pendingSources = new LinkedHashMap<>();
        for (SourceDiscoveryGitHubSearchPolicy.Candidate candidate : repositoryBatch.candidates) {
            if (isStopped() || (!manualSearch && (SourceUpdateActivityPolicy.isPlaybackActive()
                    || prefs.getBoolean("source_update_playback_active", false)))) return Result.retry();
            inspectedRepositories++;
            boolean reviewedManifestAccepted = false;
            try {
                String manifest = fetchReviewedRepositoryManifest(candidate);
                VodSourceImportParser.Result parsed = VodSourceRegistryManifestPolicy.parse(manifest);
                if (hasImportableSources(parsed)) {
                    discovered.addAll(parsed.sources);
                    successful++;
                    reviewedManifestAccepted = true;
                }
            } catch (Exception ignored) {
                // Most public TVBox repositories use ordinary config files rather than
                // MyTV's reviewed manifest format; inspect those as disabled candidates.
            }
            if (!reviewedManifestAccepted) {
                try {
                    String config = fetchRepositoryConfigCandidate(candidate);
                    List<VodSourceDefinition> candidates =
                            VodGitHubConfigCandidatePolicy.parse(config);
                    for (VodSourceDefinition source : candidates)
                        pendingSources.putIfAbsent(source.id, source);
                } catch (Exception ignored) {
                    // A repository without a supported HTTPS config is not a source.
                }
            }
        }
        // Deterministic China-first CMS seeds keep the source manager useful even when
        // GitHub repository search is rate-limited. All extracted entries remain disabled
        // until the user explicitly enables them; public visibility is not authorization.
        for (String[] mirrors : new String[][]{
                {
                        "https://cdn.jsdelivr.net/gh/jiusanzhou/tvbox@main/tvbox.json",
                        "https://raw.githubusercontent.com/jiusanzhou/tvbox/main/tvbox.json"
                },
                {
                        "https://cdn.jsdelivr.net/gh/hebijunge/tvbox-config@main/dist/ecosystems/tvbox/video-recommended.json",
                        "https://raw.githubusercontent.com/hebijunge/tvbox-config/main/dist/ecosystems/tvbox/video-recommended.json"
                }
        }) {
            for (String seedUrl : mirrors) {
                try {
                    String config = fetch(seedUrl);
                    List<VodSourceDefinition> candidates = VodGitHubConfigCandidatePolicy.parse(config);
                    if (candidates.isEmpty()) continue;
                    for (VodSourceDefinition source : candidates)
                        pendingSources.putIfAbsent(source.id, source);
                    break;
                } catch (Exception ignored) {
                    // Try the next mirror; existing sources remain untouched.
                }
            }
        }

        if (!repositoryBatch.nextCursor.isEmpty()) {
            prefs.edit().putString("vod_source_registry_repo_cursor",
                    repositoryBatch.nextCursor).apply();
        }
        VodSourceRegistryStore.RegistrySnapshot beforeMerge =
                VodSourceRegistryStore.readRegistry(context);
        java.util.HashSet<String> existingSourceIds = new java.util.HashSet<>();
        if (beforeMerge.readable) {
            for (VodSourceDefinition source : beforeMerge.sources) existingSourceIds.add(source.id);
        }
        discovered.addAll(pendingSources.values());
        if (successful == 0 && pendingSources.isEmpty()) {
            StringBuilder detail = new StringBuilder(
                    "本轮没有导入新来源；未发现可识别的 CMS/T4/M3U 配置，已有来源保持不变。");
            int shown = 0;
            for (String failure : failures) {
                if (shown++ >= 3) break;
                detail.append("\n").append(failure);
            }
            String status = detail.toString();
            prefs.edit().putString("vod_source_registry_status", status).apply();
            if (manualSearch) {
                java.util.UUID pendingVerification = VodSourceAutoActivationWorker.enqueue(
                        context, java.util.Collections.<String>emptyList(), true);
                Data.Builder output = new Data.Builder().putString("status", status)
                        .putInt("candidate_count", 0).putInt("added_count", 0);
                if (pendingVerification != null)
                    output.putString("verification_work_id", pendingVerification.toString());
                return Result.success(output.build());
            }
            return Result.retry();
        }
        int added = VodSourceRegistryStore.merge(context, discovered);
        if (!isRegistryMergeSuccessful(added)) {
            // A valid upstream manifest is not a successful refresh when the
            // persisted registry could not be read or safely updated.
            prefs.edit().putString("vod_source_registry_status",
                    "影视源注册表读取或保存失败，本次保留旧数据并等待重试").apply();
            return Result.retry();
        }
        ArrayList<String> newCandidateIds = new ArrayList<>();
        for (VodSourceDefinition candidate : pendingSources.values()) {
            if (!existingSourceIds.contains(candidate.id)) newCandidateIds.add(candidate.id);
        }
        java.util.UUID verificationWorkId = VodSourceAutoActivationWorker.enqueue(
                context, newCandidateIds, manualSearch);
        VodSourceRegistryStore.RegistrySnapshot afterMerge =
                VodSourceRegistryStore.readRegistry(context);
        int totalSources = afterMerge.readable ? afterMerge.sources.size() : 0;
        int enabledSources = 0;
        if (afterMerge.readable) {
            for (VodSourceDefinition source : afterMerge.sources) if (source.enabled) enabledSources++;
        }
        StringBuilder status = new StringBuilder("搜索完成：仓库候选 ")
                .append(searchedRepositories).append(" 个，实际检查 ")
                .append(inspectedRepositories).append(" 个；识别来源 ")
                .append(discovered.size()).append(" 条，新增 ")
                .append(added).append(" 条；本机来源 ")
                .append(totalSources).append(" 条，已启用 ")
                .append(enabledSources).append(" 条。");
        if (pendingSources.size() > 0)
            status.append("新发现候选需通过接口验收后自动启用，或在来源管理中手动启用。");
        if (!failures.isEmpty()) {
            status.append("部分检索失败：");
            for (int i = 0; i < failures.size() && i < 3; i++) {
                if (i > 0) status.append("；");
                status.append(failures.get(i));
            }
        }
        String statusText = status.toString();
        prefs.edit()
                .putLong("vod_source_registry_last_success", System.currentTimeMillis())
                .putInt("vod_source_registry_discovery_version", DISCOVERY_VERSION)
                .putString("vod_source_registry_status", statusText)
                .apply();
        Data.Builder output = new Data.Builder().putString("status", statusText)
                .putInt("candidate_count", pendingSources.size())
                .putInt("added_count", added).putInt("total_count", totalSources)
                .putInt("enabled_count", enabledSources);
        if (verificationWorkId != null)
            output.putString("verification_work_id", verificationWorkId.toString());
        return Result.success(output.build());
    }

    /** Empty or unsupported manifests must never advance the successful-refresh timestamp. */
    static boolean hasImportableSources(VodSourceImportParser.Result parsed) {
        return parsed != null && parsed.sources != null && !parsed.sources.isEmpty();
    }

    /** Registry merge returns -1 when the persisted snapshot cannot be safely updated. */
    static boolean isRegistryMergeSuccessful(int addedCount) {
        return addedCount >= 0;
    }

    /** Fetch only the reviewed manifest paths on the repository's declared default branch. */
    private String fetchReviewedRepositoryManifest(
            SourceDiscoveryGitHubSearchPolicy.Candidate candidate) throws Exception {
        if (!SourceDiscoveryGitHubSearchPolicy.isSafeBranch(candidate.defaultBranch))
            throw new IllegalArgumentException("unsafe repository branch");
        String root = "https://raw.githubusercontent.com/" + candidate.owner + "/"
                + candidate.repository + "/" + candidate.defaultBranch + "/";
        Exception last = null;
        for (String path : new String[]{"vod-sources.json", "config/vod-sources.json"}) {
            try {
                String body = fetch(root + path);
                String trimmed = body.trim();
                if (trimmed.startsWith("{") || trimmed.startsWith("[")) return body;
                last = new IllegalArgumentException("manifest is not JSON");
            } catch (Exception failure) {
                last = failure;
            }
        }
        throw last == null ? new IllegalStateException("reviewed manifest missing") : last;
    }

    /**
     * Inspects the repository's recursive Git tree rather than guessing a few fixed
     * filenames. Only bounded, small JSON blobs are fetched; remote scripts are never run.
     */
    private String fetchRepositoryConfigCandidate(
            SourceDiscoveryGitHubSearchPolicy.Candidate candidate) throws Exception {
        if (!SourceDiscoveryGitHubSearchPolicy.isSafeBranch(candidate.defaultBranch))
            throw new IllegalArgumentException("unsafe repository branch");
        String branch = java.net.URLEncoder.encode(candidate.defaultBranch, "UTF-8");
        String treeUrl = "https://api.github.com/repos/" + candidate.owner + "/"
                + candidate.repository + "/git/trees/" + branch + "?recursive=1";
        JSONObject tree = new JSONObject(fetch(treeUrl));
        JSONArray entries = tree.optJSONArray("tree");
        if (entries == null) throw new IllegalArgumentException("repository tree unavailable");
        ArrayList<String> paths = rankCandidateConfigPaths(entries);
        Exception last = null;
        for (String path : paths) {
            if (isStopped()) throw new java.io.InterruptedIOException("worker stopped");
            try {
                String raw = "https://raw.githubusercontent.com/" + candidate.owner + "/"
                        + candidate.repository + "/" + candidate.defaultBranch + "/" + path;
                String body = fetch(raw);
                if (!VodGitHubConfigCandidatePolicy.parse(body).isEmpty()) return body;
                last = new IllegalArgumentException("JSON has no supported safe CMS/T4/M3U sources");
            } catch (Exception failure) {
                last = failure;
            }
        }
        throw last == null ? new IllegalStateException("no candidate JSON config in repository tree") : last;
    }

    /** Prioritizes recognizable config names while still discovering unfamiliar JSON paths. */
    static ArrayList<String> rankCandidateConfigPaths(JSONArray entries) {
        java.util.TreeMap<Integer, java.util.TreeSet<String>> ranked = new java.util.TreeMap<>();
        for (int i = 0; i < entries.length(); i++) {
            JSONObject row = entries.optJSONObject(i);
            if (row == null || !"blob".equals(row.optString("type", ""))) continue;
            String path = row.optString("path", "").trim();
            if (path.isEmpty() || path.length() > 512 || path.startsWith("/")
                    || path.contains("..") || !path.toLowerCase(java.util.Locale.ROOT).endsWith(".json"))
                continue;
            long size = row.optLong("size", 0L);
            if (size <= 0L || size > 2L * 1024L * 1024L) continue;
            String lower = path.toLowerCase(java.util.Locale.ROOT);
            if (lower.contains("node_modules/") || lower.contains("vendor/")
                    || lower.contains("test/") || lower.contains("example/") || lower.contains("examples/")) continue;
            int score = 0;
            String file = lower.substring(lower.lastIndexOf('/') + 1);
            if (file.equals("vod-sources.json")) score += 100;
            if (file.equals("tvbox.json") || file.equals("xyqtvbox.json")) score += 90;
            if (file.equals("video-recommended.json") || file.equals("sites.json")) score += 80;
            if (file.equals("source.json") || file.equals("config.json")) score += 65;
            if (lower.contains("vod") || lower.contains("video") || lower.contains("movie")
                    || lower.contains("site") || lower.contains("source")) score += 25;
            if (lower.contains("tvbox") || lower.contains("catvod") || lower.contains("iptv")
                    || lower.contains("cms")) score += 20;
            if (score == 0) continue;
            ranked.computeIfAbsent(-score, ignored -> new java.util.TreeSet<>()).add(path);
        }
        ArrayList<String> result = new ArrayList<>();
        for (java.util.TreeSet<String> group : ranked.values()) {
            for (String path : group) {
                result.add(path);
                if (result.size() >= 8) return result;
            }
        }
        return result;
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
        if (!SourceDiscoveryGitHubSearchPolicy.isSafeBranch(branch)) return;
        String root = "https://raw.githubusercontent.com/" + owner + "/" + repository
                + "/" + branch + "/";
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
                    || "api.github.com".equalsIgnoreCase(url.getHost())
                    || "cdn.jsdelivr.net".equalsIgnoreCase(url.getHost()))) {
                throw new IllegalArgumentException("only HTTPS GitHub manifests are accepted");
            }
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(4000);
            connection.setReadTimeout(7000);
            connection.setInstanceFollowRedirects(false);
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
