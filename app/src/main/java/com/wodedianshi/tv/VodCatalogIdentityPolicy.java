package com.wodedianshi.tv;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Conservative cross-provider identity matching for the VOD catalogue.
 *
 * Metadata providers often use different IDs for the same work. A shared
 * external ID is authoritative; otherwise a match requires the same media
 * type, exact known release year, a normalized title/alias intersection and
 * compatible runtime. Missing years never trigger fuzzy auto-merges.
 */
public final class VodCatalogIdentityPolicy {
    public enum MediaType {
        MOVIE, SERIES, EPISODE, DOCUMENTARY, ANIMATION, VARIETY, UNKNOWN
    }

    public static final class Candidate {
        public final MediaType mediaType;
        public final String title;
        public final Collection<String> aliases;
        public final int releaseYear;
        public final long runtimeMinutes;
        public final Map<String, String> externalIds;

        public Candidate(MediaType mediaType, String title, Collection<String> aliases,
                         int releaseYear, long runtimeMinutes,
                         Map<String, String> externalIds) {
            this.mediaType = mediaType == null ? MediaType.UNKNOWN : mediaType;
            this.title = safe(title);
            this.aliases = aliases == null ? Collections.<String>emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(aliases));
            this.releaseYear = Math.max(0, releaseYear);
            this.runtimeMinutes = Math.max(0L, runtimeMinutes);
            this.externalIds = externalIds == null ? Collections.<String, String>emptyMap()
                    : Collections.unmodifiableMap(new java.util.LinkedHashMap<>(externalIds));
        }
    }

    private static final Set<String> TRUSTED_ID_NAMESPACES =
            Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(
                    "tmdb", "imdb", "tvdb", "tvmaze", "anilist", "mal", "wikidata")));

    private VodCatalogIdentityPolicy() {}

    /** Returns a stable provider-scoped key, or an empty string if no strong ID exists. */
    public static String strongIdentityKey(Candidate candidate) {
        if (candidate == null) return "";
        for (String namespace : TRUSTED_ID_NAMESPACES) {
            String value = externalId(candidate.externalIds, namespace);
            if (!value.isEmpty()) return namespace + ":" + value;
        }
        return "";
    }

    /** True only when evidence is strong enough for an automatic catalogue merge. */
    public static boolean canMerge(Candidate left, Candidate right) {
        if (left == null || right == null || left.mediaType != right.mediaType
                || left.mediaType == MediaType.UNKNOWN) return false;

        for (String namespace : TRUSTED_ID_NAMESPACES) {
            String a = externalId(left.externalIds, namespace);
            String b = externalId(right.externalIds, namespace);
            if (!a.isEmpty() && !b.isEmpty() && a.equals(b)) return true;
        }

        // Title-only matches are unsafe for remakes and records with incomplete dates.
        if (left.releaseYear <= 0 || right.releaseYear <= 0
                || left.releaseYear != right.releaseYear) return false;
        if (!runtimeCompatible(left.runtimeMinutes, right.runtimeMinutes)) return false;

        Set<String> leftTitles = titleKeys(left);
        if (leftTitles.isEmpty()) return false;
        for (String key : titleKeys(right)) {
            if (leftTitles.contains(key)) return true;
        }
        return false;
    }

    /** NFKC normalization preserves Chinese/Japanese/Korean letters while removing punctuation noise. */
    public static String normalizeTitle(String value) {
        String normalized = Normalizer.normalize(safe(value), Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT);
        StringBuilder result = new StringBuilder(normalized.length());
        for (int offset = 0; offset < normalized.length();) {
            int codePoint = normalized.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (Character.isLetterOrDigit(codePoint)) result.appendCodePoint(codePoint);
        }
        return result.toString();
    }

    private static Set<String> titleKeys(Candidate candidate) {
        LinkedHashSet<String> keys = new LinkedHashSet<>();
        addTitle(keys, candidate.title);
        for (String alias : candidate.aliases) addTitle(keys, alias);
        return keys;
    }

    private static void addTitle(Set<String> keys, String title) {
        String key = normalizeTitle(title);
        if (!key.isEmpty()) keys.add(key);
    }

    private static boolean runtimeCompatible(long a, long b) {
        if (a <= 0L || b <= 0L) return true; // Unknown runtime is not contradictory evidence.
        long difference = Math.abs(a - b);
        long tolerance = Math.max(12L, Math.round(Math.max(a, b) * 0.15d));
        return difference <= tolerance;
    }

    private static String externalId(Map<String, String> ids, String namespace) {
        if (ids == null || ids.isEmpty()) return "";
        for (Map.Entry<String, String> entry : ids.entrySet()) {
            if (namespace.equals(normalizeNamespace(entry.getKey()))) {
                String value = safe(entry.getValue()).toLowerCase(Locale.ROOT);
                if (value.startsWith(namespace + ":")) value = value.substring(namespace.length() + 1);
                if (!value.isEmpty()) return value;
            }
        }
        return "";
    }

    private static String normalizeNamespace(String value) {
        String key = safe(value).toLowerCase(Locale.ROOT).replace("-", "").replace("_", "");
        if ("themoviedb".equals(key)) return "tmdb";
        if ("imdbid".equals(key)) return "imdb";
        if ("thetvdb".equals(key)) return "tvdb";
        return key;
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
