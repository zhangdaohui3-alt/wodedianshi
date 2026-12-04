package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Normalizes common CMS JSON and MacCMS-style XML list responses.
 * Parsing preserves source/episode choices; it does not assert playability.
 */
public final class TVBoxCmsResponseParser {
    private TVBoxCmsResponseParser() {}

    public static final class Episode {
        public final String name;
        public final String url;
        private Episode(String name, String url) {
            this.name = name;
            this.url = url;
        }
    }

    public static final class PlayLine {
        public final String name;
        public final List<Episode> episodes;
        private PlayLine(String name, List<Episode> episodes) {
            this.name = name;
            this.episodes = Collections.unmodifiableList(new ArrayList<>(episodes));
        }
    }

    public static final class Video {
        public final String id;
        public final String title;
        public final String poster;
        public final String remarks;
        public final String category;
        public final List<PlayLine> playLines;

        private Video(String id, String title, String poster, String remarks,
                      String category, List<PlayLine> playLines) {
            this.id = id;
            this.title = title;
            this.poster = poster;
            this.remarks = remarks;
            this.category = category;
            this.playLines = Collections.unmodifiableList(new ArrayList<>(playLines));
        }

        /** True only when at least one parsed episode has a syntactically valid URI. */
        public boolean hasPlaybackCandidate() {
            for (PlayLine line : playLines) {
                for (Episode episode : line.episodes) {
                    if (TVBoxSourcePolicy.isPlaybackUriCandidate(episode.url)) return true;
                }
            }
            return false;
        }
    }

    public static final class Page {
        public final List<Video> videos;
        public final int page;
        public final int pageCount;
        public final int total;

        private Page(List<Video> videos, int page, int pageCount, int total) {
            this.videos = Collections.unmodifiableList(new ArrayList<>(videos));
            this.page = page;
            this.pageCount = pageCount;
            this.total = total;
        }
    }

    public static Page parseJson(String body) {
        try {
            JSONObject root = new JSONObject(body);
            JSONObject data = root.optJSONObject("data");
            JSONArray rows = root.optJSONArray("list");
            if (rows == null && data != null) rows = data.optJSONArray("list");
            if (rows == null && data != null) rows = data.optJSONArray("videos");
            if (rows == null) rows = root.optJSONArray("videos");
            if (rows == null) throw new IllegalArgumentException("CMS JSON has no video list");

            List<Video> videos = new ArrayList<>();
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row != null) videos.add(fromJson(row));
            }
            JSONObject meta = data == null ? root : data;
            return new Page(videos, positive(meta.optInt("page", 1), 1),
                    positive(meta.optInt("pagecount", meta.optInt("page_count", 1)), 1),
                    Math.max(0, meta.optInt("total", 0)));
        } catch (JSONException error) {
            throw new IllegalArgumentException("Malformed CMS JSON response", error);
        }
    }

    public static Page parseXml(String body) {
        if (body == null || body.trim().isEmpty()) {
            throw new IllegalArgumentException("CMS XML response is empty");
        }
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            try { factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true); }
            catch (Exception ignored) { /* secure parser features above remain mandatory */ }

            Document document = factory.newDocumentBuilder().parse(
                    new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)));
            Element root = document.getDocumentElement();
            NodeList rows = root.getElementsByTagName("video");
            List<Video> videos = new ArrayList<>();
            for (int i = 0; i < rows.getLength(); i++) {
                Node node = rows.item(i);
                if (node instanceof Element) videos.add(fromXml((Element) node));
            }
            int page = positive(intValue(firstText(root, "page")), 1);
            int pageCount = positive(intValue(firstText(root, "pagecount", "page_count")), 1);
            int total = Math.max(0, intValue(firstText(root, "total")));
            return new Page(videos, page, pageCount, total);
        } catch (Exception error) {
            if (error instanceof IllegalArgumentException) throw (IllegalArgumentException) error;
            throw new IllegalArgumentException("Malformed or unsafe CMS XML response", error);
        }
    }

    private static Video fromJson(JSONObject row) {
        String id = first(row, "vod_id", "id");
        String title = first(row, "vod_name", "name", "title");
        String poster = first(row, "vod_pic", "pic", "poster");
        String remarks = first(row, "vod_remarks", "remarks");
        String category = first(row, "type_name", "typeName", "category");
        String playFrom = first(row, "vod_play_from", "play_from", "playFrom");
        String playUrl = first(row, "vod_play_url", "play_url", "playUrl");
        return new Video(id, title, poster, remarks, category, parsePlayLines(playFrom, playUrl));
    }

    private static Video fromXml(Element row) {
        String playFrom = childText(row, "vod_play_from", "play_from", "playFrom");
        String playUrl = childText(row, "vod_play_url", "play_url", "playUrl");
        return new Video(childText(row, "vod_id", "id"),
                childText(row, "vod_name", "name", "title"),
                childText(row, "vod_pic", "pic", "poster"),
                childText(row, "vod_remarks", "remarks"),
                childText(row, "type_name", "typeName", "category"),
                parsePlayLines(playFrom, playUrl));
    }

    private static List<PlayLine> parsePlayLines(String names, String urls) {
        List<PlayLine> result = new ArrayList<>();
        if (urls == null || urls.trim().isEmpty()) return result;
        String[] urlLines = urls.split("\\$\\$\\$", -1);
        String[] nameLines = names == null ? new String[0] : names.split("\\$\\$\\$", -1);
        for (int i = 0; i < urlLines.length; i++) {
            String rawLine = urlLines[i].trim();
            if (rawLine.isEmpty()) continue;
            String lineName = i < nameLines.length && !nameLines[i].trim().isEmpty()
                    ? nameLines[i].trim() : "线路 " + (i + 1);
            List<Episode> episodes = new ArrayList<>();
            String[] entries = rawLine.split("#", -1);
            for (int j = 0; j < entries.length; j++) {
                String entry = entries[j].trim();
                if (entry.isEmpty()) continue;
                int separator = entry.indexOf('$');
                String episodeName = separator < 0 ? "播放 " + (j + 1)
                        : entry.substring(0, separator).trim();
                String episodeUrl = separator < 0 ? entry : entry.substring(separator + 1).trim();
                if (!episodeUrl.isEmpty()) episodes.add(new Episode(
                        episodeName.isEmpty() ? "播放 " + (j + 1) : episodeName, episodeUrl));
            }
            if (!episodes.isEmpty()) result.add(new PlayLine(lineName, episodes));
        }
        return result;
    }

    private static String first(JSONObject row, String... keys) {
        for (String key : keys) {
            Object value = row.opt(key);
            if (value instanceof String || value instanceof Number) {
                String text = String.valueOf(value).trim();
                if (!text.isEmpty()) return text;
            }
        }
        return "";
    }

    private static String childText(Element parent, String... names) {
        for (String name : names) {
            NodeList nodes = parent.getElementsByTagName(name);
            if (nodes.getLength() > 0 && nodes.item(0).getParentNode() == parent) {
                String value = nodes.item(0).getTextContent();
                if (value != null && !value.trim().isEmpty()) return value.trim();
            }
        }
        return "";
    }

    private static String firstText(Element root, String... names) {
        return childText(root, names);
    }

    private static int intValue(String value) {
        try { return Integer.parseInt(value == null ? "" : value.trim()); }
        catch (Exception ignored) { return 0; }
    }

    private static int positive(int value, int fallback) {
        return value > 0 ? value : fallback;
    }
}
