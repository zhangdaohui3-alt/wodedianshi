package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Adapter for TVBox type-3 and CatVod Java Spider playerContent responses. */
public final class VodSpiderProtocol {
    public enum PlayKind { DIRECT, NEEDS_PARSER, INVALID }

    public static final class Quality {
        public final String name;
        public final String url;
        private Quality(String name, String url) {
            this.name = name == null || name.trim().isEmpty() ? "线路" : name.trim();
            this.url = url;
        }
    }

    public static final class Subtitle {
        public final String url;
        public final String name;
        public final String language;
        public final String mimeType;
        /** CatVod flag 1 selects by default; 2 marks a forced subtitle. */
        public final int flag;
        private Subtitle(String url,String name,String language,String mimeType,int flag) {
            this.url=url; this.name=name; this.language=language;
            this.mimeType=mimeType; this.flag=flag;
        }
    }

    public static final class DanmakuSource {
        public final String url;
        public final String name;
        public final Map<String,String> headers;
        private DanmakuSource(String url, String name, Map<String,String> headers) {
            this.url=url;
            this.name=name;
            this.headers=Collections.unmodifiableMap(new LinkedHashMap<>(
                    headers == null ? Collections.<String,String>emptyMap() : headers));
        }
    }

    /** CatVod DRM metadata retained without guessing an unsupported scheme. */
    public static final class DrmInfo {
        public final String key;
        public final String type;
        public final Map<String,String> headers;
        public final boolean forceKey;
        private DrmInfo(String key, String type, Map<String,String> headers, boolean forceKey) {
            this.key=key; this.type=type;
            this.headers=Collections.unmodifiableMap(new LinkedHashMap<>(headers));
            this.forceKey=forceKey;
        }
    }

    public static final class SkipSegment {
        public final String type;
        public final long startMs;
        /** -1 means an ending segment continues to the end of the media. */
        public final long endMs;
        private SkipSegment(String type,long startMs,long endMs) {
            this.type=type; this.startMs=startMs; this.endMs=endMs;
        }
    }

    public static final class PlayResult {
        public final PlayKind kind;
        public final String url;
        public final String parser;
        public final String flag;
        public final Map<String,String> headers;
        /** All valid CatVod Url.values entries, in provider order. */
        public final List<Quality> qualities;
        /** Selected quality index from CatVod Url.position, defaulting to zero. */
        public final int selectedQuality;
        /** CatVod playback start position in milliseconds. */
        public final long startPositionMs;
        public final String format;
        public final String description;
        /** Original response retained for later subtitle/DRM/skip/detail adaptation. */
        public final String rawPayload;
        public final List<Subtitle> subtitles;
        public final List<SkipSegment> skips;
        public final List<DanmakuSource> danmaku;
        public final DrmInfo drm;

        private PlayResult(PlayKind kind, String url, String parser, String flag,
                           Map<String,String> headers, List<Quality> qualities,
                           int selectedQuality, long startPositionMs, String format,
                           String description, String rawPayload,
                           List<Subtitle> subtitles,List<SkipSegment> skips,
                           List<DanmakuSource> danmaku, DrmInfo drm) {
            this.kind=kind; this.url=url; this.parser=parser; this.flag=flag;
            this.headers=Collections.unmodifiableMap(new LinkedHashMap<>(headers));
            this.qualities=Collections.unmodifiableList(new ArrayList<>(qualities));
            this.selectedQuality=selectedQuality; this.startPositionMs=startPositionMs;
            this.format=format; this.description=description; this.rawPayload=rawPayload;
            this.subtitles=Collections.unmodifiableList(new ArrayList<>(subtitles));
            this.skips=Collections.unmodifiableList(new ArrayList<>(skips));
            this.danmaku=Collections.unmodifiableList(new ArrayList<>(danmaku));
            this.drm=drm;
        }
    }

    private static final int MAX_QUALITIES = 128;
    private VodSpiderProtocol() {}

    /**
     * Accepts the TVBox string/array URL forms and CatVod Url model:
     * {values:[{n:"清晰度",v:"https://..." }],position:0}.
     * parse/jx responses remain explicitly parser-required; a VIP page is never
     * mistaken for a media stream.
     */
    public static PlayResult parsePlayerContent(String payload) throws JSONException {
        if(payload==null || payload.trim().isEmpty()) return invalid("");
        String body=payload.trim();
        if(isHttpUrl(body)) {
            List<Quality> single=Collections.singletonList(new Quality("默认",body));
            return direct(body,"","",Collections.emptyMap(),single,0,0L,"","",body);
        }
        JSONObject root;
        try { root=new JSONObject(body); }
        catch(JSONException notObject) {
            try {
                Object decoded=new org.json.JSONTokener(body).nextValue();
                if(decoded instanceof String && isHttpUrl((String)decoded)) {
                    String url=((String)decoded).trim();
                    return direct(url,"","",Collections.emptyMap(),
                            Collections.singletonList(new Quality("默认",url)),0,0L,"","",body);
                }
            } catch(Exception ignored) { }
            return invalid(body);
        }

        String parser=firstNonEmpty(root,"jx");
        String playUrlDirective=firstNonEmpty(root,"playUrl");
        boolean playUrlUsesParser=playUrlDirective.startsWith("json:")
                || playUrlDirective.startsWith("parse:");
        boolean playUrlIsWebParser=isHttpUrl(playUrlDirective);
        if(parser.isEmpty()&&(playUrlUsesParser||playUrlIsWebParser)) parser=playUrlDirective;
        String flag=firstNonEmpty(root,"flag");
        MediaValue media=parseMediaValue(root.opt("url"));
        if(media.qualities.isEmpty()&&!playUrlUsesParser&&!playUrlIsWebParser)
            media=parseMediaValue(root.opt("playUrl"));
        boolean needsParser=truthy(root.opt("parse")) || truthy(root.opt("jx"))
                || isHttpUrl(parser) || playUrlUsesParser || playUrlIsWebParser
                || "1".equals(root.optString("parse","").trim());
        Map<String,String> headers=parseHeaders(root.opt("header"),root.opt("headers"));
        String format=firstNonEmpty(root,"format");
        String description=firstNonEmpty(root,"desc");
        long startPosition=nonNegativeLong(root.opt("position"));
        List<Subtitle> subtitles=parseSubtitles(root.optJSONArray("subs"));
        List<SkipSegment> skips=parseSkips(root.optJSONArray("skips"));
        List<DanmakuSource> danmaku=parseDanmaku(root.opt("danmaku"));
        DrmInfo drm=parseDrm(root.opt("drm"));
        if(needsParser)
            return new PlayResult(PlayKind.NEEDS_PARSER,"",parser,flag,headers,
                    media.qualities,media.selected, startPosition,format,description,body,
                    subtitles,skips,danmaku,drm);
        if(media.qualities.isEmpty()) return invalid(body);
        Quality selected=media.qualities.get(media.selected);
        return new PlayResult(PlayKind.DIRECT,selected.url,parser,flag,headers,
                media.qualities,media.selected,startPosition,format,description,body,
                subtitles,skips,danmaku,drm);
    }

    /** Validates a Spider detail response and reports whether it contains episode groups. */
    public static boolean hasEpisodeGroups(String detailJson) {
        if(detailJson==null || detailJson.trim().isEmpty()) return false;
        try {
            JSONObject root=new JSONObject(detailJson);
            JSONArray list=root.optJSONArray("list");
            if(list==null || list.length()==0) return false;
            JSONObject first=list.optJSONObject(0);
            return first!=null && (first.has("vod_play_from") || first.has("vod_play_url"));
        } catch(JSONException invalid) { return false; }
    }

    private static List<DanmakuSource> parseDanmaku(Object raw) {
        if (raw == null) return Collections.emptyList();
        ArrayList<DanmakuSource> result = new ArrayList<>();
        if (raw instanceof String) {
            addDanmakuSource(result, (String) raw, "弹幕", Collections.<String,String>emptyMap());
        } else if (raw instanceof JSONObject) {
            JSONObject item = (JSONObject) raw;
            addDanmakuSource(result, firstNonEmpty(item, "url", "src", "v"),
                    firstNonEmpty(item, "name", "n", "label"),
                    parseHeaders(item.opt("header"), item.opt("headers")));
        } else if (raw instanceof JSONArray) {
            JSONArray values = (JSONArray) raw;
            for (int i = 0; i < values.length() && result.size() < 16; i++) {
                Object value = values.opt(i);
                if (value instanceof String) {
                    addDanmakuSource(result, (String) value, "弹幕 " + (i + 1), Collections.<String,String>emptyMap());
                } else if (value instanceof JSONObject) {
                    JSONObject item = (JSONObject) value;
                    addDanmakuSource(result, firstNonEmpty(item, "url", "src", "v"),
                            firstNonEmpty(item, "name", "n", "label"),
                            parseHeaders(item.opt("header"), item.opt("headers")));
                }
            }
        }
        return result;
    }

    private static void addDanmakuSource(List<DanmakuSource> target, String rawUrl, String name,
                                         Map<String,String> headers) {
        if (target.size() >= 16 || rawUrl == null) return;
        String url = rawUrl.trim();
        if (!isHttpUrl(url)) return;
        for (DanmakuSource existing : target) {
            if (SourceSelectionPolicy.endpointKey(existing.url)
                    .equals(SourceSelectionPolicy.endpointKey(url))) return;
        }
        target.add(new DanmakuSource(url, name, headers));
    }

    private static DrmInfo parseDrm(Object raw) {
        if (!(raw instanceof JSONObject)) return null;
        JSONObject item=(JSONObject)raw;
        String key=firstNonEmpty(item,"key");
        String type=firstNonEmpty(item,"type");
        Map<String,String> headers=parseHeaders(item.opt("header"));
        boolean forceKey=truthy(item.opt("forceKey"));
        if (key.isEmpty() && type.isEmpty() && headers.isEmpty() && !forceKey) return null;
        return new DrmInfo(key,type,headers,forceKey);
    }

    private static List<Subtitle> parseSubtitles(JSONArray values) {
        if(values==null||values.length()==0)return Collections.emptyList();
        ArrayList<Subtitle> result=new ArrayList<>();
        for(int i=0;i<values.length()&&result.size()<32;i++){
            JSONObject item=values.optJSONObject(i);
            if(item==null)continue;
            String url=firstNonEmpty(item,"url");
            if(!isHttpUrl(url))continue;
            String extension=firstNonEmpty(item,"format","ext");
            String mime=subtitleMime(extension);
            // CatVod permits an omitted format; infer it from the URL path,
            // excluding query parameters and fragments.
            if(mime.isEmpty())mime=subtitleMimeFromUrl(url);
            if(mime.isEmpty())continue;
            String name=firstNonEmpty(item,"name");
            String language=firstNonEmpty(item,"lang","language");
            // Media3 selection flags are bit flags: DEFAULT=1, FORCED=2, AUTOSELECT=4.
            int flag=item.optInt("flag",0);
            if(flag<0||(flag&~7)!=0)flag=0;
            result.add(new Subtitle(url,name,language,mime,flag));
        }
        return result;
    }

    private static String subtitleMime(String value) {
        if(value==null)return "";
        String format=value.trim().toLowerCase(java.util.Locale.ROOT);
        if(format.equals("srt")||format.equals("subrip")||format.equals("application/x-subrip"))
            return "application/x-subrip";
        if(format.equals("vtt")||format.equals("webvtt")||format.equals("text/vtt"))
            return "text/vtt";
        if(format.equals("ttml")||format.equals("dfxp")||format.equals("application/ttml+xml"))
            return "application/ttml+xml";
        if(format.equals("ass")||format.equals("ssa")||format.equals("text/x-ssa"))
            return "text/x-ssa";
        return "";
    }

    private static String subtitleMimeFromUrl(String value) {
        if(value==null||value.trim().isEmpty())return "";
        try {
            String path=URI.create(value.trim()).getPath();
            if(path==null)return "";
            int dot=path.lastIndexOf('.');
            if(dot<0||dot==path.length()-1)return "";
            return subtitleMime(path.substring(dot+1));
        } catch(RuntimeException invalid) { return ""; }
    }

    private static List<SkipSegment> parseSkips(JSONArray values) {
        if(values==null||values.length()==0)return Collections.emptyList();
        ArrayList<SkipSegment> result=new ArrayList<>();
        for(int i=0;i<values.length()&&result.size()<64;i++){
            JSONObject item=values.optJSONObject(i);
            if(item==null)continue;
            String type=firstNonEmpty(item,"type").toLowerCase(java.util.Locale.ROOT);
            if(!("opening".equals(type)||"middle".equals(type)||"ending".equals(type)))continue;
            if(!item.has("start"))continue;
            long start=strictNonNegativeLong(item.opt("start"));
            if(start<0L)continue;
            long end=item.has("end")?strictNonNegativeLong(item.opt("end")):-1L;
            if(item.has("end")&&end<0L)continue;
            if(end>=0L&&end<=start)continue;
            if(end<0L&&!"ending".equals(type))continue;
            result.add(new SkipSegment(type,start,end));
        }
        return result;
    }

    private static final class MediaValue {
        final List<Quality> qualities;
        final int selected;
        MediaValue(List<Quality> qualities,int selected) {
            this.qualities=qualities;
            this.selected=selected;
        }
    }

    /**
     * CatVod quality fallback order: try the quality after the selected one first,
     * wrap once to the beginning, and never retry the selected URL itself.
     */
    static java.util.List<Integer> orderedQualityFallbackIndexes(
            java.util.List<Quality> qualities,int selectedQuality,String selectedUrl) {
        if(qualities==null||qualities.size()<2)return java.util.Collections.emptyList();
        int size=qualities.size();
        int start=selectedQuality>=0&&selectedQuality<size?(selectedQuality+1)%size:0;
        String selectedKey=SourceSelectionPolicy.endpointKey(selectedUrl);
        java.util.HashSet<String> seen=new java.util.HashSet<>();
        seen.add(selectedKey);
        java.util.ArrayList<Integer> indexes=new java.util.ArrayList<>();
        for(int offset=0;offset<size;offset++){
            int index=(start+offset)%size;
            Quality quality=qualities.get(index);
            if(quality==null||!SourceSelectionPolicy.isHttpUrl(quality.url))continue;
            if(!seen.add(SourceSelectionPolicy.endpointKey(quality.url)))continue;
            indexes.add(index);
        }
        return java.util.Collections.unmodifiableList(indexes);
    }

    /** Only direct media qualities may enter the player failover queue.
     * Parser-required qualities are source webpages, not playable media URLs.
     */
    static java.util.List<Quality> directQualityFallbacks(PlayResult play) {
        if (play == null || play.kind != PlayKind.DIRECT || play.qualities == null
                || play.qualities.isEmpty()) return java.util.Collections.emptyList();
        return play.qualities;
    }

    private static MediaValue parseMediaValue(Object raw) {
        ArrayList<Quality> qualities=new ArrayList<>();
        int requested=0;
        int selected=0;
        boolean selectedFound=false;
        if(raw instanceof String) {
            addQuality(qualities,"默认",(String)raw);
        } else if(raw instanceof JSONArray) {
            JSONArray array=(JSONArray)raw;
            // Legacy TVBox [label,url] tuple.
            if(array.length()>=2 && array.opt(1) instanceof String
                    && isHttpUrl(array.optString(1,""))) {
                addQuality(qualities,array.optString(0,"默认"),array.optString(1,""));
            } else {
                for(int i=0;i<array.length() && qualities.size()<MAX_QUALITIES;i++) {
                    Object item=array.opt(i);
                    int before=qualities.size();
                    if(item instanceof JSONObject) addQualityObject(qualities,(JSONObject)item);
                    else if(item instanceof String) addQuality(qualities,"线路 "+(i+1),(String)item);
                    if(i==requested && qualities.size()>before) {
                        selected=before;
                        selectedFound=true;
                    }
                }
            }
        } else if(raw instanceof JSONObject) {
            JSONObject object=(JSONObject)raw;
            requested=object.optInt("position",0);
            JSONArray values=object.optJSONArray("values");
            if(values!=null) {
                for(int i=0;i<values.length() && qualities.size()<MAX_QUALITIES;i++) {
                    JSONObject item=values.optJSONObject(i);
                    int before=qualities.size();
                    if(item!=null) addQualityObject(qualities,item);
                    // CatVod position indexes the original values array, not the
                    // compacted list after invalid/non-HTTP entries are discarded.
                    if(i==requested && qualities.size()>before) {
                        selected=before;
                        selectedFound=true;
                    }
                }
            }
            if(qualities.isEmpty()) addQuality(qualities,"默认",object.optString("url",""));
        }
        if(!selectedFound) selected=0;
        return new MediaValue(qualities,selected);
    }

    private static void addQualityObject(List<Quality> target,JSONObject item) {
        String name=firstNonEmpty(item,"n","name","label");
        String url=firstNonEmpty(item,"v","url","value");
        addQuality(target,name,url);
    }

    private static void addQuality(List<Quality> target,String name,String url) {
        String value=url==null?"":url.trim();
        if(target.size()<MAX_QUALITIES && isHttpUrl(value))
            target.add(new Quality(name,value));
    }

    private static PlayResult direct(String url,String parser,String flag,
                                     Map<String,String> headers,List<Quality> qualities,
                                     int selected,long position,String format,String description,
                                     String raw) {
        return new PlayResult(PlayKind.DIRECT,url,parser,flag,headers,qualities,
                selected,position,format,description,raw,Collections.emptyList(),
                Collections.emptyList(),Collections.emptyList(),null);
    }

    private static PlayResult invalid(String raw) {
        return new PlayResult(PlayKind.INVALID,"","","",Collections.emptyMap(),
                Collections.emptyList(),0,0L,"","",raw,Collections.emptyList(),
                Collections.emptyList(),Collections.emptyList(),null);
    }

    private static String firstNonEmpty(JSONObject object,String... keys) {
        for(String key:keys) {
            Object value=object.opt(key);
            if(value instanceof String && !((String)value).trim().isEmpty())
                return ((String)value).trim();
            if(value instanceof Number || value instanceof Boolean) return String.valueOf(value);
        }
        return "";
    }

    private static boolean truthy(Object value) {
        if(value instanceof Boolean) return (Boolean)value;
        if(value instanceof Number) return ((Number)value).intValue()!=0;
        if(value instanceof String) {
            String text=((String)value).trim();
            return "1".equals(text) || "true".equalsIgnoreCase(text);
        }
        return false;
    }

    private static long strictNonNegativeLong(Object value) {
        try {
            long parsed=value instanceof Number ? ((Number)value).longValue()
                    : Long.parseLong(String.valueOf(value));
            return parsed<0L?-1L:parsed;
        } catch(RuntimeException invalid) { return -1L; }
    }

    private static long nonNegativeLong(Object value) {
        try {
            long parsed=value instanceof Number ? ((Number)value).longValue()
                    : Long.parseLong(String.valueOf(value));
            return Math.max(0L,parsed);
        } catch(RuntimeException invalid) { return 0L; }
    }

    private static Map<String,String> parseHeaders(Object... values) {
        LinkedHashMap<String,String> headers=new LinkedHashMap<>();
        for(Object raw:values) {
            JSONObject object=raw instanceof JSONObject?(JSONObject)raw:null;
            if(object==null && raw instanceof String) {
                try { object=new JSONObject((String)raw); } catch(JSONException ignored) { }
            }
            if(object==null) continue;
            JSONArray names=object.names();
            if(names==null) continue;
            for(int i=0;i<names.length() && headers.size()<32;i++) {
                String name=names.optString(i,"").trim();
                String value=object.optString(name,"").trim();
                if(name.isEmpty() || name.length()>128 || value.length()>4096
                        || !name.matches("[-A-Za-z0-9!#$%&'*+.^_|~]+")
                        || hasControl(name) || hasControl(value)) continue;
                String previous=null;
                for(String existing:headers.keySet()) {
                    if(existing.equalsIgnoreCase(name)) { previous=existing; break; }
                }
                if(previous!=null) headers.remove(previous);
                headers.put(name,value);
            }
        }
        return headers;
    }

    private static boolean hasControl(String value) {
        for(int i=0;i<value.length();i++) if(Character.isISOControl(value.charAt(i))) return true;
        return false;
    }

    private static boolean isHttpUrl(String value) {
        if(value==null || value.trim().isEmpty()) return false;
        try {
            URI uri=URI.create(value.trim());
            String scheme=uri.getScheme();
            return uri.getHost()!=null && uri.getUserInfo()==null
                    && ("http".equalsIgnoreCase(scheme)||"https".equalsIgnoreCase(scheme));
        } catch(RuntimeException invalid) { return false; }
    }
}
