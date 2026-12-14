package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * Bounded, metadata-only discovery of public GitHub repositories that may
 * publish script-free VOD source manifests. A repository is only a candidate:
 * its manifest must still be fetched, parsed, and validated before merge.
 */
public final class SourceDiscoveryGitHubSearchPolicy {
    private static final int MAX_RESULTS_PER_QUERY = 10;
    private static final int MAX_CANDIDATES = 20;

    public static final class Candidate {
        public final String owner;
        public final String repository;
        public final String defaultBranch;

        Candidate(String owner, String repository, String defaultBranch) {
            this.owner = owner;
            this.repository = repository;
            this.defaultBranch = defaultBranch;
        }

        public String repositoryUrl() {
            return "https://github.com/" + owner + "/" + repository;
        }
    }

    private SourceDiscoveryGitHubSearchPolicy() {}

    /** Keep the daily anonymous GitHub Search API budget small and predictable. */
    public static List<String> searchUrls() {
        ArrayList<String> urls = new ArrayList<>();
        urls.add(searchUrl("\"vod-sources.json\""));
        urls.add(searchUrl("TVBox CMS API"));
        urls.add(searchUrl("MacCMS vod api"));
        return urls;
    }

    private static String searchUrl(String query) {
        try {
            return "https://api.github.com/search/repositories?q="
                    + URLEncoder.encode(query, StandardCharsets.UTF_8.name())
                    + "&sort=updated&order=desc&per_page=" + MAX_RESULTS_PER_QUERY;
        } catch (Exception impossible) {
            throw new IllegalStateException("UTF-8 unavailable", impossible);
        }
    }

    /**
     * Extract only canonical owner/repository identities and default branches.
     * Archived repositories, malformed identities, and duplicate repositories
     * are discarded. Search results never become playable sources directly.
     */
    public static List<Candidate> parseSearchResults(String json) {
        LinkedHashMap<String, Candidate> unique = new LinkedHashMap<>();
        if (json == null || json.trim().isEmpty()) return new ArrayList<>();
        try {
            JSONArray items = new JSONObject(json).optJSONArray("items");
            if (items == null) return new ArrayList<>();
            for (int i = 0; i < items.length() && unique.size() < MAX_CANDIDATES; i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null || item.optBoolean("archived", false)) continue;
                String fullName = item.optString("full_name", "").trim();
                String[] parts = fullName.split("/", -1);
                if (parts.length != 2 || !isSafeSegment(parts[0]) || !isSafeSegment(parts[1])) continue;
                String branch = item.optString("default_branch", "main").trim();
                if (!isSafeSegment(branch)) branch = "main";
                String key = (parts[0] + "/" + parts[1]).toLowerCase(java.util.Locale.ROOT);
                unique.putIfAbsent(key, new Candidate(parts[0], parts[1], branch));
            }
        } catch (Exception ignored) {
            return new ArrayList<>();
        }
        return new ArrayList<>(unique.values());
    }

    private static boolean isSafeSegment(String value) {
        return value != null && value.matches("[A-Za-z0-9_.-]{1,100}")
                && !".".equals(value) && !"..".equals(value);
    }
}
