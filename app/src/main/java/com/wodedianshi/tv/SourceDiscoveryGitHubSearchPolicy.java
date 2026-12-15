package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** Bounded metadata-only GitHub repository discovery. Results are never trusted as sources. */
public final class SourceDiscoveryGitHubSearchPolicy {
    private static final int MAX_RESULTS_PER_QUERY = 10;
    private static final int MAX_CANDIDATES = 40;

    public static final class Candidate {
        public final String owner;
        public final String repository;
        public final String defaultBranch;
        Candidate(String owner, String repository, String defaultBranch) {
            this.owner = owner; this.repository = repository; this.defaultBranch = defaultBranch;
        }
        public String repositoryUrl() { return "https://github.com/" + owner + "/" + repository; }
    }

    public static final class Batch {
        public final List<Candidate> candidates;
        public final String nextCursor;
        private Batch(List<Candidate> candidates, String nextCursor) {
            this.candidates = java.util.Collections.unmodifiableList(new ArrayList<>(candidates));
            this.nextCursor = nextCursor == null ? "" : nextCursor;
        }
    }

    private SourceDiscoveryGitHubSearchPolicy() {}

    /** Different ecosystem queries are merged by repository identity before inspection. */
    public static List<String> searchUrls() {
        ArrayList<String> urls = new ArrayList<>();
        urls.add(searchUrl("TVBox"));
        urls.add(searchUrl("CatVod"));
        urls.add(searchUrl("MacCMS"));
        urls.add(searchUrl("\"vod-sources.json\""));
        return urls;
    }

    private static String searchUrl(String query) {
        try {
            return "https://api.github.com/search/repositories?q="
                    + URLEncoder.encode(query, StandardCharsets.UTF_8.name())
                    + "&sort=updated&order=desc&per_page=" + MAX_RESULTS_PER_QUERY;
        } catch (Exception impossible) { throw new IllegalStateException(impossible); }
    }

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
                if (!isSafeBranch(branch)) branch = "main";
                String key = (parts[0] + "/" + parts[1]).toLowerCase(java.util.Locale.ROOT);
                unique.putIfAbsent(key, new Candidate(parts[0], parts[1], branch));
            }
        } catch (Exception ignored) { return new ArrayList<>(); }
        return new ArrayList<>(unique.values());
    }

    /** Rotates through the deduplicated search pool so later queries are not starved by the first. */
    public static Batch selectBatch(List<Candidate> candidates, String afterRepository, int limit) {
        if (candidates == null || candidates.isEmpty() || limit <= 0)
            return new Batch(java.util.Collections.emptyList(), afterRepository);
        int start = 0;
        if (afterRepository != null && !afterRepository.trim().isEmpty()) {
            for (int i = 0; i < candidates.size(); i++) {
                Candidate candidate = candidates.get(i);
                if (candidate != null && candidate.repositoryUrl().equalsIgnoreCase(afterRepository.trim())) {
                    start = (i + 1) % candidates.size();
                    break;
                }
            }
        }
        int count = Math.min(limit, candidates.size());
        ArrayList<Candidate> selected = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Candidate candidate = candidates.get((start + i) % candidates.size());
            if (candidate != null) selected.add(candidate);
        }
        String cursor = selected.isEmpty() ? afterRepository
                : selected.get(selected.size() - 1).repositoryUrl();
        return new Batch(selected, cursor);
    }

    public static boolean isSafeBranch(String value) {
        if (value == null || value.trim().isEmpty() || value.length() > 200) return false;
        String[] segments = value.split("/", -1);
        if (segments.length > 8) return false;
        for (String segment : segments) if (!isSafeSegment(segment)) return false;
        return true;
    }

    private static boolean isSafeSegment(String value) {
        return value != null && value.matches("[A-Za-z0-9_.-]{1,100}")
                && !".".equals(value) && !"..".equals(value);
    }
}
