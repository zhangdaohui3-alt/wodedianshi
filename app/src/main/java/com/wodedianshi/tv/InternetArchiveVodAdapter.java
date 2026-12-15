package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;

/**
 * Script-free Internet Archive movie adapter.
 *
 * Search hits are discovery metadata only. A playback candidate is returned
 * only when the item declares an allowlisted standard license and contains an
 * original video file. The declaration is not legal proof: human review is
 * still required before promoting any item/source into the default registry.
 */
public final class InternetArchiveVodAdapter {
    private static final int MAX_RESULTS = 40;
    private static final int MAX_FILES = 500;

    public static final class Candidate {
        public final String identifier;
        public final String title;
        public final String year;
        public final String metadataUrl;
        public final String licenseUrl;
        public final String rights;
        public final String mediaUrl;
        public final String mediaFormat;
        public final boolean requiresHumanRightsReview;

        Candidate(String identifier, String title, String year, String metadataUrl,
                  String licenseUrl, String rights, String mediaUrl, String mediaFormat) {
            this.identifier = identifier;
            this.title = title;
            this.year = year;
            this.metadataUrl = metadataUrl;
            this.licenseUrl = licenseUrl;
            this.rights = rights;
            this.mediaUrl = mediaUrl;
            this.mediaFormat = mediaFormat;
            this.requiresHumanRightsReview = true;
        }

        public boolean isPlayableCandidate() {
            return !mediaUrl.isEmpty();
        }
    }

    private InternetArchiveVodAdapter() {}

    public static String buildSearchUrl(String rawQuery, int page) {
        String query = rawQuery == null ? "" : rawQuery.trim();
        if (query.isEmpty()) throw new IllegalArgumentException("empty Archive search query");
        // Restrict discovery to movie items and title matches; do not crawl the
        // entire Archive or confuse audio/software/text records with films.
        String lucene = "mediatype:movies AND title:\"" + query.replace("\\", " ")
                .replace("\"", " ") + "\"";
        try {
            return "https://archive.org/advancedsearch.php?q="
                    + URLEncoder.encode(lucene, "UTF-8")
                    + "&fl[]=identifier&fl[]=title&fl[]=year&rows=" + MAX_RESULTS
                    + "&page=" + Math.max(1, Math.min(250, page)) + "&output=json";
        } catch (Exception impossible) {
            throw new IllegalStateException("UTF-8 unavailable", impossible);
        }
    }

    /** Parses only identifiers/titles; no search hit is considered playable yet. */
    public static ArrayList<Candidate> parseSearchResponse(String json) {
        ArrayList<Candidate> result = new ArrayList<>();
        if (json == null || json.trim().isEmpty()) return result;
        try {
            JSONObject root = new JSONObject(json);
            JSONObject response = root.optJSONObject("response");
            JSONArray docs = response == null ? null : response.optJSONArray("docs");
            if (docs == null) return result;
            for (int i = 0; i < Math.min(docs.length(), MAX_RESULTS); i++) {
                JSONObject doc = docs.optJSONObject(i);
                if (doc == null) continue;
                String id = safeIdentifier(doc.optString("identifier", ""));
                String title = clean(doc.optString("title", ""));
                if (id.isEmpty() || title.isEmpty()) continue;
                result.add(new Candidate(id, title, doc.optString("year", ""),
                        "https://archive.org/details/" + id, "", "", "", ""));
            }
        } catch (JSONException ignored) {
            // A malformed provider response is an empty page, not a crash.
        }
        return result;
    }

    /**
     * Enriches a search hit from /metadata/{identifier}. Returns null unless
     * the item is a public movies item with an allowlisted license declaration
     * and an original, supported video file.
     */
    public static Candidate parseItemMetadata(String json, Candidate searchHit) {
        if (searchHit == null || json == null || json.trim().isEmpty()
                || !isSafeIdentifier(searchHit.identifier)) return null;
        try {
            JSONObject root = new JSONObject(json);
            if (root.has("error") || root.optBoolean("is_dark", false)
                    || root.optBoolean("nodownload", false)) return null;
            JSONObject metadata = root.optJSONObject("metadata");
            JSONArray files = root.optJSONArray("files");
            if (metadata == null || files == null
                    || !"movies".equalsIgnoreCase(metadata.optString("mediatype", ""))) {
                return null;
            }
            String license = metadata.optString("licenseurl", "").trim();
            if (!isAllowlistedLicense(license)) return null;

            String chosenName = "";
            String chosenFormat = "";
            for (int i = 0; i < Math.min(files.length(), MAX_FILES); i++) {
                JSONObject file = files.optJSONObject(i);
                if (file == null || file.optBoolean("private", false)
                        || !"original".equalsIgnoreCase(file.optString("source", ""))) {
                    continue;
                }
                String name = file.optString("name", "");
                String format = file.optString("format", "");
                if (isSupportedVideoFile(name, format)) {
                    chosenName = name;
                    chosenFormat = format;
                    break;
                }
            }
            if (chosenName.isEmpty()) return null;
            String mediaUrl = "https://archive.org/download/" + searchHit.identifier
                    + "/" + encodePathSegment(chosenName);
            String title = clean(metadata.optString("title", searchHit.title));
            if (title.isEmpty()) title = searchHit.title;
            String year = metadata.optString("year", searchHit.year);
            String rights = clean(metadata.optString("rights", ""));
            return new Candidate(searchHit.identifier, title, year,
                    searchHit.metadataUrl, license, rights, mediaUrl, chosenFormat);
        } catch (JSONException | IllegalArgumentException ignored) {
            return null;
        }
    }

    static boolean isAllowlistedLicense(String value) {
        if (value == null || value.trim().isEmpty()) return false;
        try {
            URI uri = URI.create(value.trim());
            if (!"https".equalsIgnoreCase(uri.getScheme())
                    || !"creativecommons.org".equalsIgnoreCase(uri.getHost())
                    || uri.getUserInfo() != null) return false;
            String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
            return path.equals("/publicdomain/zero/1.0/")
                    || path.equals("/publicdomain/mark/1.0/")
                    || path.equals("/licenses/by/4.0/")
                    || path.equals("/licenses/by-sa/4.0/");
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    private static boolean isSupportedVideoFile(String name, String format) {
        if (name == null || name.trim().isEmpty()) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        boolean extension = lower.endsWith(".mp4") || lower.endsWith(".m4v")
                || lower.endsWith(".mkv") || lower.endsWith(".webm")
                || lower.endsWith(".mov") || lower.endsWith(".mpg")
                || lower.endsWith(".mpeg");
        String f = format == null ? "" : format.toLowerCase(Locale.ROOT);
        boolean videoFormat = f.contains("mpeg4") || f.contains("mpeg-4")
                || f.contains("h.264") || f.contains("matroska")
                || f.contains("webm") || f.contains("mpeg2") || f.contains("mpeg1");
        return extension && videoFormat;
    }

    static boolean isSafeIdentifier(String value) {
        return value != null && safeIdentifier(value).equals(value.trim());
    }

    private static String safeIdentifier(String value) {
        if (value == null) return "";
        String id = value.trim();
        if (id.length() < 5 || id.length() > 80) return "";
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            if (!(c >= 'a' && c <= 'z') && !(c >= 'A' && c <= 'Z')
                    && !(c >= '0' && c <= '9') && c != '_' && c != '-') return "";
        }
        return id;
    }

    private static String encodePathSegment(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8").replace("+", "%20")
                    .replace("%21", "!").replace("%27", "'").replace("%28", "(")
                    .replace("%29", ")").replace("%7E", "~");
        } catch (Exception impossible) {
            throw new IllegalStateException("UTF-8 unavailable", impossible);
        }
    }

    private static String clean(String value) {
        if (value == null) return "";
        return value.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
    }
}
