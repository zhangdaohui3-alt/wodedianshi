package com.wodedianshi.tv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/** Deterministic, side-effect-free grouping of alternate URLs for one VOD episode. */
public final class VodEpisodeRoutePolicy {
    public static final class Candidate {
        public final String sourceName, episodeName, url;
        public final int sourceIndex, episodeIndex;
        private Candidate(String sourceName, String episodeName, String url,
                          int sourceIndex, int episodeIndex) {
            this.sourceName = sourceName;
            this.episodeName = episodeName;
            this.url = url;
            this.sourceIndex = sourceIndex;
            this.episodeIndex = episodeIndex;
        }

        /** Creates a same-episode fallback candidate from a CatVod quality entry. */
        public static Candidate spiderQuality(String qualityName, String url, int qualityIndex) {
            String name = qualityName == null || qualityName.trim().isEmpty()
                    ? "线路 " + (qualityIndex + 1) : qualityName.trim();
            if (qualityIndex < 0 || !SourceSelectionPolicy.isHttpUrl(url))
                throw new IllegalArgumentException("valid Spider quality URL and index are required");
            return new Candidate("Spider · " + name, name, url.trim(), 0, qualityIndex);
        }
    }

    public static final class RouteGroup {
        public final String episodeName;
        public final List<Candidate> candidates;
        private RouteGroup(String episodeName, List<Candidate> candidates) {
            this.episodeName = episodeName;
            this.candidates = Collections.unmodifiableList(new ArrayList<>(candidates));
        }
    }

    private VodEpisodeRoutePolicy() {}

    /** Preserves source order, groups normalized episode titles, and removes duplicate URLs. */
    public static List<RouteGroup> group(VodPlaybackSourceParser.Result parsed) {
        if (parsed == null || parsed.sources.isEmpty()) return Collections.emptyList();
        LinkedHashMap<String, ArrayList<Candidate>> grouped = new LinkedHashMap<>();
        LinkedHashMap<String, String> displayNames = new LinkedHashMap<>();
        for (int sourceIndex = 0; sourceIndex < parsed.sources.size(); sourceIndex++) {
            VodPlaybackSourceParser.PlaySource source = parsed.sources.get(sourceIndex);
            for (int episodeIndex = 0; episodeIndex < source.episodes.size(); episodeIndex++) {
                VodPlaybackSourceParser.Episode episode = source.episodes.get(episodeIndex);
                String key = normalize(episode.name);
                if (key.isEmpty() || !SourceSelectionPolicy.isHttpUrl(episode.url)) continue;
                ArrayList<Candidate> candidates = grouped.get(key);
                if (candidates == null) {
                    candidates = new ArrayList<>();
                    grouped.put(key, candidates);
                    displayNames.put(key, episode.name.trim());
                }
                boolean duplicate = false;
                for (Candidate candidate : candidates) {
                    if (SourceSelectionPolicy.endpointKey(candidate.url)
                            .equals(SourceSelectionPolicy.endpointKey(episode.url))) {
                        duplicate = true;
                        break;
                    }
                }
                if (!duplicate) candidates.add(new Candidate(source.name, episode.name,
                        episode.url, sourceIndex, episodeIndex));
            }
        }
        ArrayList<RouteGroup> result = new ArrayList<>();
        for (String key : grouped.keySet()) {
            ArrayList<Candidate> candidates = grouped.get(key);
            if (candidates != null && !candidates.isEmpty())
                result.add(new RouteGroup(displayNames.get(key), candidates));
        }
        return Collections.unmodifiableList(result);
    }

    /** Finds one exact episode group across a provider's playback lines. */
    public static RouteGroup findExactEpisode(VodPlaybackSourceParser.Result parsed, String requestedName) {
        String wanted = normalizeEpisodeName(requestedName);
        if (wanted.isEmpty()) return null;
        for (RouteGroup group : group(parsed)) {
            if (wanted.equals(normalizeEpisodeName(group.episodeName))) return group;
        }
        return null;
    }

    /** Returns the next candidate after the active URL, or -1 when exhausted. */
    public static int nextCandidateIndex(List<Candidate> candidates, String currentUrl) {
        if (candidates == null || candidates.isEmpty()) return -1;
        int current = -1;
        if (currentUrl != null) {
            for (int i = 0; i < candidates.size(); i++) {
                Candidate candidate = candidates.get(i);
                if (candidate != null && SourceSelectionPolicy.endpointKey(candidate.url)
                        .equals(SourceSelectionPolicy.endpointKey(currentUrl))) {
                    current = i;
                    break;
                }
            }
        }
        int next = current < 0 ? 0 : current + 1;
        while (next < candidates.size()) {
            Candidate candidate = candidates.get(next);
            if (candidate != null && SourceSelectionPolicy.isHttpUrl(candidate.url)) return next;
            next++;
        }
        return -1;
    }

    private static String normalize(String value) {
        return normalizeEpisodeName(value);
    }

    /** Shared strict episode identity normalization for every Spider provider. */
    public static String normalizeEpisodeName(String value) {
        if (value == null) return "";
        return value.trim().replaceAll("[\\s·•._-]+", "")
                .replace('：', ':').replace('（', '(').replace('）', ')')
                .toLowerCase(Locale.ROOT);
    }
}
