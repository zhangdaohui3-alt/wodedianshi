package com.wodedianshi.tv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Deterministic, side-effect-free grouping of alternate URLs for one VOD episode. */
public final class VodEpisodeRoutePolicy {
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
            return spiderPlayResult(sourceId, episodeId, episodeName, play,
                    Collections.<String, String>emptyMap());
        }

        /** Merges site defaults with playerContent overrides before building direct routes. */
        public static RouteGroup spiderPlayResult(String sourceId, String episodeId,
                                                   String episodeName,
                                                   VodSpiderProtocol.PlayResult play,
                                                   Map<String, String> baseHeaders) {
            if (sourceId == null || sourceId.trim().isEmpty()
                    || episodeId == null || episodeId.trim().isEmpty()
                    || episodeName == null || episodeName.trim().isEmpty()
                    || play == null || play.kind != VodSpiderProtocol.PlayKind.DIRECT
                    || play.qualities.isEmpty()) {
                throw new IllegalArgumentException("Spider direct playback identity and routes are required");
            }
            LinkedHashMap<String, String> mergedHeaders = new LinkedHashMap<>();
            if (baseHeaders != null) mergedHeaders.putAll(baseHeaders);
            if (play.headers != null) mergedHeaders.putAll(play.headers);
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
                String identity = routeIdentity(quality.url, mergedHeaders);
                for (Candidate current : routes) {
                    if (identity.equals(routeIdentity(current.url, current.requestHeaders))) {
                        duplicate = true;
                        break;
                    }
                }
                if (!duplicate) {
                    String name = quality.name == null || quality.name.trim().isEmpty()
                            ? "线路 " + (i + 1) : quality.name.trim();
                    routes.add(new Candidate("Spider · " + name, episodeName, quality.url,
                            0, i, sourceId.trim(), episodeId.trim(), mergedHeaders));
                }
            }
            if (routes.isEmpty()) throw new IllegalArgumentException("Spider returned no valid direct routes");
            return new RouteGroup(episodeName.trim(), routes);
        }

        /**
         * Adapts an externally resolved CatVod parser result into the shared same-episode route pool.
         * The parser page itself is never exposed as a playable URL.
         */
        /** Builds an ordered same-episode route group from all successful HTTP parser results. */
        public static RouteGroup spiderResolvedPlayResults(String sourceId, String episodeId,
                                                           String episodeName,
                                                           List<VodSpiderParserResolver.Resolved> resolvedRoutes) {
            return spiderResolvedPlayResults(sourceId, episodeId, episodeName, resolvedRoutes,
                    Collections.<String, String>emptyMap());
        }

        /** Retains provider defaults while replacing credentials for each parser route. */
        public static RouteGroup spiderResolvedPlayResults(String sourceId, String episodeId,
                                                           String episodeName,
                                                           List<VodSpiderParserResolver.Resolved> resolvedRoutes,
                                                           Map<String, String> baseHeaders) {
            if (sourceId == null || sourceId.trim().isEmpty()
                    || episodeId == null || episodeId.trim().isEmpty()
                    || episodeName == null || episodeName.trim().isEmpty()
                    || resolvedRoutes == null || resolvedRoutes.isEmpty()) {
                throw new IllegalArgumentException("Spider resolved routes require provider and episode identity");
            }
            ArrayList<Candidate> routes = new ArrayList<>();
            for (VodSpiderParserResolver.Resolved resolved : resolvedRoutes) {
                if (resolved == null || !SourceSelectionPolicy.isHttpUrl(resolved.url)) continue;
                boolean duplicate = false;
                String identity = routeIdentity(resolved.url, resolved.headers);
                for (Candidate current : routes) {
                    if (identity.equals(routeIdentity(current.url, current.requestHeaders))) {
                        duplicate = true;
                        break;
                    }
                }
                if (!duplicate && routes.size() < 128) {
                    routes.add(spiderQuality(sourceId, episodeId, episodeName,
                            resolved.parserName, resolved.url, routes.size(),
                            VodRequestHeaders.merge(baseHeaders, resolved.headers)));
                }
            }
            if (routes.isEmpty()) throw new IllegalArgumentException("Spider parsers returned no valid media routes");
            return new RouteGroup(episodeName.trim(), routes);
        }

        /** Backward-compatible single parser result adapter; multi-parser callers use spiderResolvedPlayResults. */
        public static RouteGroup spiderResolvedPlayResult(String sourceId, String episodeId,
                                                          String episodeName, String mediaUrl,
                                                          Map<String, String> headers) {
            Candidate route = spiderQuality(sourceId, episodeId, episodeName,
                    "解析线路", mediaUrl, 0, headers);
            return new RouteGroup(episodeName.trim(), Collections.singletonList(route));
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

    /**
     * A media endpoint may serve different accounts or origins depending on request headers.
     * Keep those as separate fallback routes; normalize header names but preserve values.
     */
    private static String routeIdentity(String url, Map<String, String> headers) {
        java.util.TreeMap<String, String> normalized = new java.util.TreeMap<>();
        if (headers != null) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                if (entry.getKey() != null) {
                    normalized.put(entry.getKey().toLowerCase(Locale.ROOT),
                            entry.getValue() == null ? "" : entry.getValue());
                }
            }
        }
        return SourceSelectionPolicy.endpointKey(url) + "\n" + normalized.toString();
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
        return nextCandidateIndex(candidates, currentUrl, null);
    }

    /**
     * Header-aware advancement is required when one endpoint serves multiple accounts.
     * Current playback headers may include provider defaults in addition to the candidate's
     * own overrides, so candidate headers are matched as a case-insensitive subset.
     */
    public static int nextCandidateIndex(List<Candidate> candidates, String currentUrl,
                                         Map<String, String> currentHeaders) {
        if (candidates == null || candidates.isEmpty()) return -1;
        int current = -1;
        if (currentUrl != null) {
            String endpoint = SourceSelectionPolicy.endpointKey(currentUrl);
            if (currentHeaders != null) {
                // Playback headers are merged: the active request can contain provider
                // defaults plus the selected route's overrides. A simple first subset
                // match can therefore identify an earlier, less-specific credential
                // variant and retry the route which just failed. Prefer the most
                // specific matching candidate; equal-specificity matches are ambiguous
                // and must fail closed rather than risk replaying the wrong route.
                int bestSpecificity = -1;
                boolean ambiguous = false;
                for (int i = 0; i < candidates.size(); i++) {
                    Candidate candidate = candidates.get(i);
                    if (candidate == null || !endpoint.equals(
                            SourceSelectionPolicy.endpointKey(candidate.url))
                            || !headersMatch(candidate.requestHeaders, currentHeaders)) {
                        continue;
                    }
                    int specificity = candidate.requestHeaders == null
                            ? 0 : candidate.requestHeaders.size();
                    if (specificity > bestSpecificity) {
                        bestSpecificity = specificity;
                        current = i;
                        ambiguous = false;
                    } else if (specificity == bestSpecificity) {
                        ambiguous = true;
                    }
                }
                if (ambiguous) current = -1;
            }
            // A URL can represent multiple credential variants. If headers were supplied
            // but none identifies the active variant, never silently rewind to the first
            // credential: that can replay a failed account forever. Keep the legacy URL-only
            // fallback only when this endpoint has exactly one candidate.
            if (current < 0) {
                int endpointMatches = 0;
                int onlyMatch = -1;
                for (int i = 0; i < candidates.size(); i++) {
                    Candidate candidate = candidates.get(i);
                    if (candidate != null && endpoint.equals(
                            SourceSelectionPolicy.endpointKey(candidate.url))) {
                        endpointMatches++;
                        onlyMatch = i;
                    }
                }
                if (currentHeaders == null) {
                    // Preserve the legacy URL-only contract: when credentials are
                    // unavailable, advance from the first matching route so the
                    // remaining same-endpoint variants are still tried in order.
                    for (int i = 0; i < candidates.size(); i++) {
                        Candidate candidate = candidates.get(i);
                        if (candidate != null && endpoint.equals(
                                SourceSelectionPolicy.endpointKey(candidate.url))) {
                            current = i;
                            break;
                        }
                    }
                } else if (endpointMatches == 1) {
                    current = onlyMatch;
                } else if (endpointMatches > 1) {
                    return -1;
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

    /**
     * Selects the complete request-header set for the next route.
     * Spider candidates carry fully resolved provider + playerContent/parser
     * headers; replacing prevents credentials from a failed route leaking forward.
     * CMS/T4 candidates carry only route overrides, so retain provider defaults.
     */
    public static Map<String, String> requestHeadersForCandidate(
            Map<String, String> currentHeaders, Candidate candidate) {
        if (candidate == null) return currentHeaders == null
                ? Collections.<String, String>emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(currentHeaders));
        if (!candidate.sourceId.isEmpty()) {
            return Collections.unmodifiableMap(
                    new LinkedHashMap<>(candidate.requestHeaders));
        }
        return VodRequestHeaders.merge(currentHeaders, candidate.requestHeaders);
    }

    private static boolean headersMatch(Map<String, String> candidateHeaders,
                                        Map<String, String> currentHeaders) {
        if (candidateHeaders == null || candidateHeaders.isEmpty()) return true;
        if (currentHeaders == null || currentHeaders.isEmpty()) return false;
        for (Map.Entry<String, String> expected : candidateHeaders.entrySet()) {
            String expectedName = expected.getKey();
            if (expectedName == null) continue;
            boolean found = false;
            for (Map.Entry<String, String> actual : currentHeaders.entrySet()) {
                if (actual.getKey() != null
                        && expectedName.equalsIgnoreCase(actual.getKey())
                        && java.util.Objects.equals(expected.getValue(), actual.getValue())) {
                    found = true;
                    break;
                }
            }
            if (!found) return false;
        }
        return true;
    }

    private static String normalize(String value) {
        return normalizeEpisodeName(value);
    }

    /**
     * Extracts the exact episode suffix carried by source labels such as
     * "CMS · provider · line · 第01集" or "Spider · provider · line · 第01集".
     */
    public static String episodeNameFromRouteLabel(String label) {
        if (label == null) return "";
        String value = label.trim();
        int marker = value.lastIndexOf(" · ");
        // A bare provider label ("CMS · source") has no episode identity.
        // A route label carries at least provider + line/source + episode.
        if (marker < 0 || marker + 3 >= value.length()) return "";
        int previousMarker = value.lastIndexOf(" · ", marker - 1);
        if (previousMarker < 0) return "";
        return value.substring(marker + 3).trim();
    }

    /** Shared strict episode identity normalization for every Spider provider. */
    public static String normalizeEpisodeName(String value) {
        if (value == null) return "";
        return value.trim().replaceAll("[\\s·•._-]+", "")
                .replace('：', ':').replace('（', '(').replace('）', ')')
                .toLowerCase(Locale.ROOT);
    }
}
