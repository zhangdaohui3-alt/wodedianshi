package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Read-only Internet Archive catalogue adapter.
 *
 * Discovery, rights evidence and playback candidates are intentionally separate:
 * a public metadata record is not proof of public-domain status or streamability.
 */
public final class InternetArchiveCatalogProvider {
    public static final String PROVIDER_ID = "internet-archive";
    private static final String SEARCH_ENDPOINT = "https://archive.org/advancedsearch.php";
    private static final String METADATA_ENDPOINT = "https://archive.org/metadata/";
    private static final int CONNECT_TIMEOUT_MS = 5000;
    private static final int READ_TIMEOUT_MS = 8000;
    private static final int MAX_RESPONSE_BYTES = 2 * 1024 * 1024;

    public enum RightsStatus {
        RIGHTS_UNKNOWN,
        RIGHTS_CLAIMED_PUBLIC,
        LICENSE_DECLARED,
        RESTRICTED
    }

    public static final class SearchPage {
        public final int page;
        public final int rows;
        public final long total;
        public final List<SearchHit> hits;

        SearchPage(int page, int rows, long total, List<SearchHit> hits) {
            this.page = page;
            this.rows = rows;
            this.total = total;
            this.hits = Collections.unmodifiableList(new ArrayList<>(hits));
        }
    }

    public static final class SearchHit {
        public final String identifier;
        public final String title;
        public final String creator;
        public final String date;
        public final String description;
        public final String language;
        public final String licenseUrl;

        SearchHit(JSONObject json) {
            identifier = clean(json.optString("identifier", ""));
            title = clean(json.optString("title", ""));
            creator = clean(json.optString("creator", ""));
            date = clean(json.optString("date", json.optString("year", "")));
            description = clean(json.optString("description", ""));
            language = clean(json.optString("language", ""));
            licenseUrl = clean(json.optString("licenseurl", ""));
        }
    }

    public static final class PlaybackCandidate {
        public final String fileName;
        public final String format;
        public final long sizeBytes;
        public final String url;

        PlaybackCandidate(String fileName, String format, long sizeBytes, String url) {
            this.fileName = fileName;
            this.format = format;
            this.sizeBytes = sizeBytes;
            this.url = url;
        }
    }

    public static final class ItemRecord {
        public final String identifier;
        public final String title;
        public final String creator;
        public final String date;
        public final String description;
        public final String language;
        public final String rightsText;
        public final String licenseUrl;
        public final RightsStatus rightsStatus;
        public final List<String> collections;
        public final List<PlaybackCandidate> playbackCandidates;
        public final String detailsUrl;

        ItemRecord(String identifier, String title, String creator, String date,
                   String description, String language, String rightsText,
                   String licenseUrl, RightsStatus rightsStatus, List<String> collections,
                   List<PlaybackCandidate> playbackCandidates) {
            this.identifier = identifier;
            this.title = title;
            this.creator = creator;
            this.date = date;
            this.description = description;
            this.language = language;
            this.rightsText = rightsText;
            this.licenseUrl = licenseUrl;
            this.rightsStatus = rightsStatus;
            this.collections = Collections.unmodifiableList(new ArrayList<>(collections));
            this.playbackCandidates = Collections.unmodifiableList(
                    new ArrayList<>(playbackCandidates));
            this.detailsUrl = "https://archive.org/details/" + identifier;
        }
    }

    /** Executes one bounded Advanced Search page. Call from a worker thread. */
    public SearchPage search(String rawQuery, int requestedPage, int requestedRows) throws Exception {
        String query = clean(rawQuery);
        if (query.isEmpty()) return new SearchPage(1, 0, 0, Collections.<SearchHit>emptyList());
        int page = Math.max(1, requestedPage);
        int rows = Math.max(1, Math.min(100, requestedRows));
        String expression = "mediatype:movies AND (title:\"" + escapeQuery(query)
                + "\" OR description:\"" + escapeQuery(query)
                + "\" OR subject:\"" + escapeQuery(query)
                + "\" OR creator:\"" + escapeQuery(query) + "\")";
        String[] fields = {"identifier", "title", "creator", "date", "year",
                "description", "language", "licenseurl"};
        StringBuilder endpoint = new StringBuilder(SEARCH_ENDPOINT)
                .append("?q=").append(encode(expression))
                .append("&output=json&rows=").append(rows)
                .append("&page=").append(page);
        for (String field : fields) endpoint.append("&fl[]=").append(encode(field));
        JSONObject root = new JSONObject(get(endpoint.toString()));
        JSONObject response = root.optJSONObject("response");
        if (response == null) throw new IllegalStateException("Archive.org search response missing");
        JSONArray docs = response.optJSONArray("docs");
        ArrayList<SearchHit> hits = new ArrayList<>();
        if (docs != null) {
            for (int i = 0; i < docs.length(); i++) {
                JSONObject doc = docs.optJSONObject(i);
                if (doc == null) continue;
                SearchHit hit = new SearchHit(doc);
                if (!hit.identifier.isEmpty() && !hit.title.isEmpty()) hits.add(hit);
            }
        }
        return new SearchPage(page, rows, response.optLong("numFound", 0L), hits);
    }

    /** Loads complete item metadata and derives conservative rights/file evidence. */
    public ItemRecord loadItem(String rawIdentifier) throws Exception {
        String identifier = clean(rawIdentifier);
        if (!identifier.matches("[A-Za-z0-9_-]{1,80}")) {
            throw new IllegalArgumentException("Invalid Internet Archive identifier");
        }
        JSONObject root = new JSONObject(get(METADATA_ENDPOINT + encode(identifier)));
        JSONObject metadata = root.optJSONObject("metadata");
        if (metadata == null) throw new IllegalStateException("Archive.org item metadata missing");

        String title = clean(metadata.optString("title", identifier));
        String creator = clean(metadata.optString("creator", ""));
        String date = clean(metadata.optString("date", metadata.optString("year", "")));
        String description = clean(metadata.optString("description", ""));
        String language = clean(metadata.optString("language", ""));
        String rights = clean(metadata.optString("rights", ""));
        String license = clean(metadata.optString("licenseurl", ""));
        boolean restricted = truthy(metadata.opt("access-restricted-item"))
                || truthy(metadata.opt("private"));
        RightsStatus status = classifyRights(rights, license, restricted);

        ArrayList<String> collections = strings(metadata.opt("collection"));
        ArrayList<PlaybackCandidate> candidates = selectPlaybackCandidates(
                identifier, root.optJSONArray("files"));
        return new ItemRecord(identifier, title, creator, date, description, language,
                rights, license, status, collections, candidates);
    }

    static RightsStatus classifyRights(String rights, String licenseUrl, boolean restricted) {
        if (restricted) return RightsStatus.RESTRICTED;
        String claim = clean(rights).toLowerCase(java.util.Locale.ROOT);
        String license = clean(licenseUrl).toLowerCase(java.util.Locale.ROOT);
        if (license.startsWith("https://creativecommons.org/licenses/")
                || license.startsWith("http://creativecommons.org/licenses/")
                || license.startsWith("https://creativecommons.org/publicdomain/")) {
            return RightsStatus.LICENSE_DECLARED;
        }
        if (claim.contains("public domain") || claim.contains("public-domain")
                || claim.contains("publicdomain")) {
            // Uploader metadata is a claim, not an independent legal verification.
            return RightsStatus.RIGHTS_CLAIMED_PUBLIC;
        }
        return RightsStatus.RIGHTS_UNKNOWN;
    }

    static List<PlaybackCandidate> selectPlaybackCandidates(String identifier, JSONArray files) {
        if (files == null || identifier == null || identifier.isEmpty()) {
            return Collections.emptyList();
        }
        ArrayList<PlaybackCandidate> candidates = new ArrayList<>();
        for (int i = 0; i < files.length(); i++) {
            JSONObject file = files.optJSONObject(i);
            if (file == null || truthy(file.opt("private"))
                    || truthy(file.opt("access-restricted-item"))) continue;
            String name = clean(file.optString("name", ""));
            String format = clean(file.optString("format", ""));
            String lowerName = name.toLowerCase(java.util.Locale.ROOT);
            String lowerFormat = format.toLowerCase(java.util.Locale.ROOT);
            if (name.isEmpty() || lowerName.endsWith("_meta.xml")
                    || lowerName.endsWith("_files.xml")
                    || lowerName.endsWith("_reviews.xml")) continue;
            // Only select explicit video formats. MP4 is a candidate, not a
            // promise that codecs, access policy or remote playback will work.
            if (!(lowerFormat.contains("mpeg4") || lowerFormat.contains("mp4")
                    || lowerFormat.contains("h.264") || lowerFormat.contains("h264")
                    || lowerName.endsWith(".mp4") || lowerName.endsWith(".m4v"))) continue;
            long size = parseLong(file.optString("size", "0"));
            String url = "https://archive.org/download/" + encode(identifier)
                    + "/" + encodePathSegment(name);
            candidates.add(new PlaybackCandidate(name, format, size, url));
        }
        candidates.sort((a, b) -> {
            boolean aMp4 = a.fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".mp4");
            boolean bMp4 = b.fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".mp4");
            if (aMp4 != bMp4) return aMp4 ? -1 : 1;
            return Long.compare(b.sizeBytes, a.sizeBytes);
        });
        return Collections.unmodifiableList(candidates);
    }

    private static ArrayList<String> strings(Object value) {
        ArrayList<String> result = new ArrayList<>();
        if (value instanceof JSONArray) {
            JSONArray array = (JSONArray) value;
            for (int i = 0; i < array.length(); i++) {
                String item = clean(array.optString(i, ""));
                if (!item.isEmpty()) result.add(item);
            }
        } else if (value != null) {
            String item = clean(String.valueOf(value));
            if (!item.isEmpty()) result.add(item);
        }
        return result;
    }

    private static String get(String address) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("User-Agent", "MyTV-Android/4.x (read-only catalogue client)");
        try {
            int status = connection.getResponseCode();
            if (status == 429) throw new java.io.IOException("Archive.org rate limited (HTTP 429)");
            if (status < 200 || status >= 300) {
                throw new java.io.IOException("Archive.org HTTP " + status);
            }
            try (InputStream input = connection.getInputStream();
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (Thread.currentThread().isInterrupted()) {
                        throw new java.io.InterruptedIOException("Archive.org request cancelled");
                    }
                    if (output.size() + count > MAX_RESPONSE_BYTES) {
                        throw new java.io.IOException("Archive.org response exceeded size limit");
                    }
                    output.write(buffer, 0, count);
                }
                return new String(output.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            connection.disconnect();
        }
    }

    private static boolean truthy(Object value) {
        if (value instanceof Boolean) return (Boolean) value;
        if (value instanceof Number) return ((Number) value).intValue() != 0;
        String text = clean(value == null ? "" : String.valueOf(value));
        return "1".equals(text) || "true".equalsIgnoreCase(text) || "yes".equalsIgnoreCase(text);
    }

    private static long parseLong(String value) {
        try { return Math.max(0L, Long.parseLong(clean(value))); }
        catch (Exception ignored) { return 0L; }
    }

    private static String encode(String value) {
        try { return URLEncoder.encode(value, "UTF-8"); }
        catch (Exception impossible) { throw new IllegalStateException(impossible); }
    }

    private static String encodePathSegment(String value) {
        return encode(value).replace("+", "%20");
    }

    private static String escapeQuery(String value) {
        return value.replace("\\", " ").replace("\"", " ").trim();
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
