package com.wodedianshi.tv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Deterministic, side-effect-free grouping of alternate URLs for one VOD episode. */
public final class VodEpisodeRoutePolicy {
    private static final Pattern PART_SUFFIX_PATTERN =
            Pattern.compile("(?:\\\\((上|下|前篇|后篇|後篇|part[12])\\\\)|(上|下|前篇|后篇|後篇|part[12]))$");
    private static final Pattern SEASON_EPISODE_PATTERN =
            Pattern.compile("^(?:s0*(\\\\d+)e0*(\\\\d+)|第0*(\\\\d+)季第0*(\\\\d+)(?:集|话|話|回|期))$");
    private static final Pattern MARKED_EPISODE_PATTERN =
            Pattern.compile("^(?:第)?0*(\\\\d+)(?:集|话|話|回|期)$");
    private static final Pattern PREFIXED_EPISODE_PATTERN =
            Pattern.compile("^(?:ep|episode|e)0*(\\\\d+)$");
    private static final Pattern BARE_ORDINAL_PATTERN =
            Pattern.compile("^0*([0-9]{1,3})$");
    public static final class Candidate {
        public final String sourceName, episodeName, url;
        /** Stable provider and episode identities survive engine and route handoff. */
        public final String sourceId, episodeId;
        /** HTTP headers emitted by Spider playerContent; immutable and case-preserving. */
        public final Map<String, String> requestHeaders;
        public final int sourceIndex, episodeIndex;
        private Candidate(String sourceName, String episodeName, String url,
                          int sourceIndex, int episodeIndex) {
            this(sourceName, episodeName, url, sourceIndex, episodeIndex, "", "",
                    Collections.<String, String>emptyMap());
        }
        private Candidate(String sourceName, String episodeName, String url,
                          int sourceIndex, int episodeIndex, String sourceId, String episodeId,
                          Map<String, String> requestHeaders) {
            this.sourceName = sourceName;
            this.episodeName = episodeName;
            this.url = url;
            this.sourceIndex = sourceIndex;
            this.episodeIndex = episodeIndex;
            this.sourceId = sourceId == null ? "" : sourceId;
            this.episodeId = episodeId == null ? "" : episodeId;
            this.requestHeaders = Collections.unmodifiableMap(
                    new LinkedHashMap<>(requestHeaders == null
                            ? Collections.<String, String>emptyMap() : requestHeaders));
        }

        /**
         * Adapts every direct CatVod quality into the shared episode route group.
         * Parser-required results are deliberately rejected: a webpage is not a playable route.
         * This is the common handoff shape for Java/JAR, QuickJS and CPython runtimes.
         */
        public static RouteGroup spiderPlayResult(String sourceId, String episodeId,
                                                   String episodeName,
                                                   VodSpiderProtocol.PlayResult play) {
            if (sourceId == null || sourceId.trim().isEmpty()
                    || episodeId == null || episodeId.trim().isEmpty()
                    || episodeName == null || episodeName.trim().isEmpty()
                    || play == null || play.kind != VodSpiderProtocol.PlayKind.DIRECT
                    || play.qualities.isEmpty()) {
                throw new IllegalArgumentException("Spider direct playback identity and routes are required");
            }
            ArrayList<Candidate> routes = new ArrayList<>();
            // Start with CatVod's explicitly selected quality, then retain every
            // other valid quality in provider order as automatic same-episode fallbacks.
            // This keeps the user's chosen quality first without losing alternate routes.
            int selected = play.selectedQuality >= 0 && play.selectedQuality < play.qualities.size()
                    ? play.selectedQuality : 0;
            for (int offset = 0; offset < play.qualities.size() && routes.size() < 128; offset++) {
                int i = offset == 0 ? selected : (offset <= selected ? offset - 1 : offset);
                VodSpiderProtocol.Quality quality = play.qualities.get(i);
                if (quality == null || !SourceSelectionPolicy.isHttpUrl(quality.url)) continue;
                boolean duplicate = false;
                String endpoint = SourceSelectionPolicy.endpointKey(quality.url);
                for (Candidate current : routes) {
                    if (endpoint.equals(SourceSelectionPolicy.endpointKey(current.url))) {
                        duplicate = true;
                        break;
                    }
                }
                if (!duplicate) {
                    String name = quality.name == null || quality.name.trim().isEmpty()
                            ? "线路 " + (i + 1) : quality.name.trim();
                    routes.add(new Candidate("Spider · " + name, episodeName, quality.url,
                            0, i, sourceId.trim(), episodeId.trim(), play.headers));
                }
            }
            if (routes.isEmpty()) throw new IllegalArgumentException("Spider returned no valid direct routes");
            return new RouteGroup(episodeName.trim(), routes);
        }

        /** Wraps a registered Spider proxy URL while retaining provider/episode identity. */
        public static Candidate spiderProxy(String sourceId, String episodeId, String episodeName,
                                            String proxyUrl, Map<String, String> headers) {
            if (sourceId == null || sourceId.trim().isEmpty()
                    || episodeId == null || episodeId.trim().isEmpty()
                    || episodeName == null || episodeName.trim().isEmpty()
                    || !SourceSelectionPolicy.isHttpUrl(proxyUrl)) {
                throw new IllegalArgumentException("Spider proxy route identity and HTTP URL are required");
            }
            return new Candidate("Spider · 代理流", episodeName.trim(), proxyUrl.trim(),
                    0, 0, sourceId.trim(), episodeId.trim(), headers);
        }

        /** Creates a same-episode fallback candidate from a CatVod quality entry. */
        public static Candidate spiderQuality(String qualityName, String url, int qualityIndex) {
            String name = qualityName == null || qualityName.trim().isEmpty()
                    ? "线路 " + (qualityIndex + 1) : qualityName.trim();
            if (qualityIndex < 0 || !SourceSelectionPolicy.isHttpUrl(url))
                throw new IllegalArgumentException("valid Spider quality URL and index are required");
            return new Candidate("Spider · " + name, name, url.trim(), 0, qualityIndex);
        }

        /** Creates a Spider quality fallback without dropping its provider, episode or headers. */
        public static Candidate spiderQuality(String sourceId, String episodeId,
                                              String episodeName, String qualityName,
                                              String url, int qualityIndex,
                                              Map<String, String> requestHeaders) {
            String name = qualityName == null || qualityName.trim().isEmpty()
                    ? "线路 " + (qualityIndex + 1) : qualityName.trim();
            if (sourceId == null || sourceId.trim().isEmpty()
                    || episodeId == null || episodeId.trim().isEmpty()
                    || episodeName == null || episodeName.trim().isEmpty()
                    || qualityIndex < 0 || !SourceSelectionPolicy.isHttpUrl(url)) {
                throw new IllegalArgumentException("Spider quality identity and HTTP route are required");
            }
            return new Candidate("Spider · " + name, episodeName.trim(), url.trim(),
                    0, qualityIndex, sourceId.trim(), episodeId.trim(), requestHeaders);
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

    /**
     * Shared strict episode identity normalization for every Spider provider.
     *
     * Providers often expose the same episode using different explicit ordinal
     * forms (第01集, EP1, 01, S01E003). Canonicalize only those structured labels;
     * ordinary title text remains exact and is never promoted to an episode match.
     */
    public static String normalizeEpisodeName(String value) {
        if (value == null) return "";
        String normalized = value.trim().replaceAll("[\\s·•._-]+", "")
                .replace('：', ':').replace('（', '(').replace('）', ')')
                .toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) return "";

        String part = "";
        Matcher partMatcher = Pattern.compile("(?:\\((上|下|前篇|后篇|後篇|part[12])\\)|(上|下|前篇|后篇|後篇|part[12]))$")
                .matcher(normalized);
        if (partMatcher.find()) {
            part = partMatcher.group(1) != null ? partMatcher.group(1) : partMatcher.group(2);
            normalized = normalized.substring(0, partMatcher.start());
        }

        Matcher seasonEpisode = Pattern.compile("^(?:s0*(\\d+)e0*(\\d+)|第0*(\\d+)季第0*(\\d+)(?:集|话|話|回|期))$")
                .matcher(normalized);
        if (seasonEpisode.matches()) {
            String season = seasonEpisode.group(1) != null
                    ? seasonEpisode.group(1) : seasonEpisode.group(3);
            String episode = seasonEpisode.group(2) != null
                    ? seasonEpisode.group(2) : seasonEpisode.group(4);
            return "season:" + canonicalNumber(season) + ":episode:"
                    + canonicalNumber(episode) + partSuffix(part);
        }

        Matcher markedEpisode = Pattern.compile("^(?:第)?0*(\\d+)(?:集|话|話|回|期)$")
                .matcher(normalized);
        if (markedEpisode.matches()) {
            return "episode:" + canonicalNumber(markedEpisode.group(1)) + partSuffix(part);
        }

        Matcher prefixedEpisode = Pattern.compile("^(?:ep|episode|e)0*(\\d+)$")
                .matcher(normalized);
        if (prefixedEpisode.matches()) {
            return "episode:" + canonicalNumber(prefixedEpisode.group(1)) + partSuffix(part);
        }

        // A bare one-to-three digit label is commonly used as an episode index.
        // Longer numbers remain ordinary text to avoid interpreting years as episodes.
        Matcher bareOrdinal = BARE_ORDINAL_PATTERN.matcher(normalized);
        if (bareOrdinal.matches()) {
            return "episode:" + canonicalNumber(bareOrdinal.group(1)) + partSuffix(part);
        }

        return normalized + partSuffix(part);
    }

    private static String canonicalNumber(String value) {
        try {
            return Long.toString(Long.parseLong(value));
        } catch (RuntimeException ignored) {
            return value;
        }
    }

    private static String partSuffix(String part) {
        return part == null || part.isEmpty() ? "" : ":part:" + part;
    }
}
