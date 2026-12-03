package com.wodedianshi.tv;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Urgent, channel-scoped source refresh. Unlike the catalogue worker this task
 * deliberately runs during playback, but it is bounded to a few regional feeds
 * and a small number of probes. It never changes the currently selected source.
 */
public final class CurrentChannelSourceRefreshWorker extends Worker {
  private static final int MAX_FEED_BYTES = 5 * 1024 * 1024;
  private static final int MAX_CANDIDATES = 36;
  private static final int MAX_PROBES = 10;
  private static final int MAX_SOURCES = 5;

  public CurrentChannelSourceRefreshWorker(@NonNull Context context, @NonNull WorkerParameters params) {
    super(context, params);
  }

  @NonNull @Override public Result doWork() {
    SharedPreferences prefs = getApplicationContext().getSharedPreferences("mytv", 0);
    String requestedName = getInputData().getString("channel_name");
    String requestedGroup = getInputData().getString("channel_group");
    String requestedUrl = getInputData().getString("channel_url");
    if (requestedName == null || requestedName.trim().isEmpty()) return Result.failure();

    try {
      JSONArray saved = new JSONArray(prefs.getString("channels", "[]"));
      int targetIndex = findTarget(saved, requestedName, requestedGroup, requestedUrl);
      if (targetIndex < 0) {
        saveResult(prefs, "单频道刷新已取消：频道已变更或不在列表中");
        return Result.success();
      }
      JSONObject target = saved.getJSONObject(targetIndex);
      LinkedHashSet<String> existing = new LinkedHashSet<>();
      JSONArray oldSources = target.optJSONArray("sources");
      if (oldSources != null) for (int i = 0; i < oldSources.length(); i++) {
        String u = oldSources.optString(i, "");
        if (isHttp(u)) existing.add(u);
      }
      String primary = target.optString("url", "");
      if (isHttp(primary)) existing.add(primary);

      String[] feeds = feedsForChannel(requestedName, requestedGroup);
      ArrayList<String> candidates = new ArrayList<>();
      Set<String> blocked = prefs.getStringSet("blocked_ad_sources", java.util.Collections.emptySet());
      String wanted = canonicalName(requestedName);
      for (String feed : feeds) {
        if (isStopped() || candidates.size() >= MAX_CANDIDATES) break;
        HttpURLConnection connection = null;
        try {
          connection = (HttpURLConnection) new URL(feed).openConnection();
          connection.setConnectTimeout(3500);
          connection.setReadTimeout(5000);
          connection.setInstanceFollowRedirects(true);
          connection.setRequestProperty("User-Agent", "MyTV/3.0 Android TV");
          int code = connection.getResponseCode();
          if (code < 200 || code >= 300) continue;
          String playlist;
          try (InputStream in = connection.getInputStream()) {
            playlist = read(in, MAX_FEED_BYTES);
          }
          if (!playlist.replace("\uFEFF", "").trim().startsWith("#EXTM3U")) continue;
          for (PlaylistParser.ChannelSource entry : PlaylistParser.parse(playlist, 20000)) {
            if (wanted.equals(canonicalName(entry.name)) && isHttp(entry.url)
                && !blocked.contains(entry.url) && !existing.contains(entry.url) && !candidates.contains(entry.url)) {
              candidates.add(entry.url);
              if (candidates.size() >= MAX_CANDIDATES) break;
            }
          }
        } catch (Exception ignored) {
          // One unavailable directory must not prevent checking the others.
        } finally {
          if (connection != null) connection.disconnect();
        }
      }

      int checked = 0;
      int added = 0;
      ArrayList<String> verifiedCandidates = new ArrayList<>();
      for (String candidate : candidates) {
        if (isStopped() || checked >= MAX_PROBES) break;
        checked++;
        if (probe(candidate)) {
          existing.add(candidate);
          verifiedCandidates.add(candidate);
          added++;
        }
      }

      int actuallyAdded = 0;
      // Serialize the read/merge/write transaction with the global catalogue worker.
      // Re-read inside the lock so neither worker can commit a stale channels snapshot.
      synchronized (ChannelCatalogCommitLock.LOCK) {
      JSONArray latest = new JSONArray(prefs.getString("channels", "[]"));
      int latestIndex = findTarget(latest, requestedName, requestedGroup, requestedUrl);
      if (latestIndex < 0) {
        saveResult(prefs, "单频道刷新结果已丢弃：频道在刷新期间发生变化");
        return Result.success();
      }
      JSONObject latestTarget = latest.getJSONObject(latestIndex);
      LinkedHashSet<String> merged = new LinkedHashSet<>();
      JSONArray latestSources = latestTarget.optJSONArray("sources");
      String latestPrimary = latestTarget.optString("url", "");
      String activeUrl = "";
      int previousActive = latestTarget.optInt("activeSource", 0);
      if (latestSources != null && previousActive >= 0 && previousActive < latestSources.length()) {
        activeUrl = latestSources.optString(previousActive, "");
      }
      if (isHttp(latestPrimary)) merged.add(latestPrimary);
      if (isHttp(activeUrl)) merged.add(activeUrl);
      // Keep the primary and currently playing backup first. Freshly verified
      // sources get priority over stale backups when a channel already has five.
      for (String u : verifiedCandidates) {
        if (merged.size() >= MAX_SOURCES) break;
        merged.add(u);
      }
      if (latestSources != null) for (int i = 0; i < latestSources.length(); i++) {
        if (merged.size() >= MAX_SOURCES) break;
        String u = latestSources.optString(i, "");
        if (isHttp(u)) merged.add(u);
      }
      JSONArray output = new JSONArray();
      int newActiveIndex = 0;
      int index = 0;
      for (String u : merged) {
        if (index >= MAX_SOURCES) break;
        output.put(u);
        if (u.equals(activeUrl)) newActiveIndex = index;
        index++;
      }
      for (String candidate : verifiedCandidates) {
        if (latestSources == null || !contains(latestSources, candidate)) {
          if (contains(output, candidate)) actuallyAdded++;
        }
      }
      if (output.length() > 0) {
        latestTarget.put("sources", output);
        latestTarget.put("activeSource", newActiveIndex);
        // Keep url untouched; the current source remains selected at its new index.
        JSONObject refreshVersions = new JSONObject(prefs.getString("current_channel_refresh_versions", "{}"));
        long refreshedAt = System.currentTimeMillis();
        String requestedIdentity = channelCommitIdentity(requestedName,
            requestedGroup == null ? "" : requestedGroup, requestedUrl == null ? "" : requestedUrl);
        String currentIdentity = channelCommitIdentity(latestTarget.optString("name",""),
            latestTarget.optString("group",""), latestTarget.optString("url",""));
        // Cover both the identity captured by the initiating UI and the latest
        // primary URL, which may have been reranked while this task was probing.
        refreshVersions.put(requestedIdentity, refreshedAt);
        refreshVersions.put(currentIdentity, refreshedAt);
        prefs.edit().putString("channels", latest.toString())
            .putString("current_channel_refresh_versions", refreshVersions.toString())
            .putLong("current_channel_refresh_time_ms", refreshedAt)
            .apply();
      }
      }
      saveResult(prefs, "已刷新 " + requestedName + "：检测 " + checked + " 条候选线路，实际加入 " + actuallyAdded
          + " 条通过预检的备用线路。当前播放未被主动打断；预检通过不代表设备端画面和声音已验证。");
      return Result.success();
    } catch (Exception e) {
      saveResult(prefs, "单频道刷新失败，原有线路已保留：" + e.getClass().getSimpleName());
      return Result.retry();
    }
  }

  private String[] feedsForChannel(String name, String group) {
    String identity = ((name == null ? "" : name) + " " + (group == null ? "" : group))
        .toLowerCase(Locale.ROOT);
    String cctv = "https://raw.githubusercontent.com/best-fan/iptv-sources/main/cn_cctv.m3u8";
    String province = "https://raw.githubusercontent.com/best-fan/iptv-sources/main/cn_province.m3u8";
    String cn = "https://iptv-org.github.io/iptv/countries/cn.m3u";
    String hk = "https://iptv-org.github.io/iptv/countries/hk.m3u";
    String mo = "https://iptv-org.github.io/iptv/countries/mo.m3u";
    String tw = "https://iptv-org.github.io/iptv/countries/tw.m3u";
    if (identity.contains("台湾") || identity.contains("台灣") || identity.contains("中天")
        || identity.contains("民视") || identity.contains("民視") || identity.contains("三立")) {
      return new String[] {tw, cn};
    }
    if (identity.contains("澳门") || identity.contains("澳門") || identity.contains("macau")) {
      return new String[] {mo, cn};
    }
    if (identity.contains("香港") || identity.contains("hong kong") || identity.contains("tvb")
        || identity.contains("凤凰") || identity.contains("鳳凰") || identity.contains("翡翠")) {
      return new String[] {hk, cn};
    }
    String normalized = canonicalName(name);
    if (normalized.startsWith("CCTV-") || normalized.startsWith("中央电视台")) {
      return new String[] {cctv, cn};
    }
    if (normalized.contains("卫视") || identity.contains("地方") || identity.contains("省台")) {
      return new String[] {province, cn};
    }
    return new String[] {cctv, province, cn, hk, mo, tw};
  }

  private String channelCommitIdentity(String name,String group,String url) {
    return name.length()+":"+name+group.length()+":"+group+url.length()+":"+url;
  }

  private int findTarget(JSONArray channels, String name, String group, String url) throws Exception {
    String wanted = canonicalName(name);
    int nameMatch = -1;
    for (int i = 0; i < channels.length(); i++) {
      JSONObject c = channels.optJSONObject(i);
      if (c == null || !wanted.equals(canonicalName(c.optString("name")))) continue;
      if (group != null && !group.isEmpty() && !group.equals(c.optString("group", ""))) continue;
      if (url != null && !url.isEmpty()) {
        if (url.equals(c.optString("url")) || contains(c.optJSONArray("sources"), url)) return i;
        // The original primary endpoint is no longer part of this channel: treat
        // the request as stale instead of falling back to another same-name entry.
        continue;
      }
      if (nameMatch < 0) nameMatch = i;
    }
    // Match by channel identity first. A shared stream URL must never cause this
    // task to refresh a different channel that happens to reuse that endpoint.
    return nameMatch;
  }

  private boolean contains(JSONArray values, String value) {
    if (values == null) return false;
    for (int i = 0; i < values.length(); i++) if (value.equals(values.optString(i))) return true;
    return false;
  }

  private boolean probe(String address) {
    try {
      return probeManifestOrMedia(address, 0);
    } catch (Exception ignored) {
      return false;
    }
  }

  private boolean probeManifestOrMedia(String address, int depth) throws Exception {
    if (depth > 2) return false;
    byte[] first = fetch(address, 65536);
    if (first == null || first.length == 0) return false;
    String text = new String(first, "UTF-8").replace("\uFEFF", "");
    if (!text.trim().startsWith("#EXTM3U")) {
      return MediaPayloadValidator.looksLikeMediaPayload(first);
    }
    String[] lines = text.replace("\r", "").split("\\n");
    String nextResource = null;
    boolean master = false;
    for (int i = 0; i < lines.length; i++) {
      String line = lines[i].trim();
      if (line.startsWith("#EXT-X-STREAM-INF:")) {
        master = true;
        for (int j = i + 1; j < lines.length; j++) {
          String candidate = lines[j].trim();
          if (!candidate.isEmpty() && !candidate.startsWith("#")) {
            nextResource = candidate;
            break;
          }
        }
        if (nextResource != null) break;
      }
      if (line.startsWith("#EXTINF:")) {
        for (int j = i + 1; j < lines.length; j++) {
          String candidate = lines[j].trim();
          if (!candidate.isEmpty() && !candidate.startsWith("#")) {
            nextResource = candidate;
            break;
          }
        }
        if (nextResource != null) break;
      }
    }
    if (nextResource == null) return false;
    String resolved = new URL(new URL(address), nextResource).toString();
    if (master) return probeManifestOrMedia(resolved, depth + 1);
    byte[] payload = fetch(resolved, 32768);
    return payload != null && MediaPayloadValidator.looksLikeHlsSegment(payload);
  }

  private byte[] fetch(String address, int limit) throws Exception {
    HttpURLConnection c = null;
    try {
      c = (HttpURLConnection) new URL(address).openConnection();
      c.setConnectTimeout(2500);
      c.setReadTimeout(3000);
      c.setInstanceFollowRedirects(true);
      c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) MyTV/3.0");
      c.setRequestProperty("Range", "bytes=0-" + (limit - 1));
      int code = c.getResponseCode();
      if (code < 200 || code >= 400) return null;
      String type = c.getContentType();
      if (type != null && type.toLowerCase(Locale.ROOT).contains("text/html")) return null;
      try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
        byte[] buffer = new byte[4096];
        int count, total = 0;
        while ((count = in.read(buffer)) != -1 && total < limit) {
          int take = Math.min(count, limit - total);
          out.write(buffer, 0, take);
          total += take;
          if (total >= limit) break;
        }
        return out.toByteArray();
      }
    } finally {
      if (c != null) c.disconnect();
    }
  }

  private String read(InputStream in, int limit) throws Exception {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buffer = new byte[8192];
    int count, total = 0;
    while ((count = in.read(buffer)) != -1) {
      total += count;
      if (total > limit) throw new java.io.IOException("playlist too large");
      out.write(buffer, 0, count);
    }
    return out.toString("UTF-8");
  }

  private boolean isHttp(String value) {
    return value != null && (value.startsWith("http://") || value.startsWith("https://"));
  }

  private String canonicalName(String name) {
    String value = name == null ? "" : name.trim().toUpperCase(Locale.ROOT)
        .replaceAll("[\\s_—–·•]", "");
    java.util.regex.Matcher matcher = java.util.regex.Pattern
        .compile("(?:CCTV|中央电视台|央视)-?(\\d{1,2}\\+?|NEWS|4K|8K)").matcher(value);
    if (matcher.find()) return "CCTV-" + matcher.group(1);
    String[] chineseNumbers = {"", "一", "二", "三", "四", "五", "六", "七", "八", "九",
        "十", "十一", "十二", "十三", "十四", "十五", "十六", "十七"};
    for (int i = 1; i < chineseNumbers.length; i++) {
      if (value.matches(".*中央(?:电视台)?" + chineseNumbers[i] + "套.*")) return "CCTV-" + i;
    }
    if (value.contains("中央电视台综合频道")) return "CCTV-1";
    if (value.contains("中央电视台财经频道")) return "CCTV-2";
    if (value.contains("中央电视台综艺频道")) return "CCTV-3";
    if (value.contains("中央电视台中文国际频道")) return "CCTV-4";
    if (value.contains("中央电视台体育频道")) return "CCTV-5";
    if (value.contains("中央电视台电影频道")) return "CCTV-6";
    value = value.replace("超高清", "").replace("高清", "").replace("超清", "")
        .replace("1080P", "").replace("720P", "").replace("HD", "")
        .replace("FHD", "").replace("直播", "");
    if (value.endsWith("湖南台")) return "湖南卫视";
    if (value.endsWith("浙江台")) return "浙江卫视";
    if (value.endsWith("江苏台")) return "江苏卫视";
    if (value.endsWith("东方台")) return "东方卫视";
    if (value.endsWith("北京台")) return "北京卫视";
    if (value.endsWith("广东台")) return "广东卫视";
    return value;
  }

  private void saveResult(SharedPreferences prefs, String result) {
    prefs.edit().putString("current_channel_refresh_result", result)
        .putString("current_channel_refresh_time", String.valueOf(System.currentTimeMillis())).apply();
  }
}
