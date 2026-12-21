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
        public final String click;
        /** Original response retained for later subtitle/DRM/skip/detail adaptation. */
        public final String rawPayload;

        private PlayResult(PlayKind kind, String url, String parser, String flag,
                           Map<String,String> headers, List<Quality> qualities,
                           int selectedQuality, long startPositionMs, String format,
                           String description, String click, String rawPayload) {
            this.kind=kind; this.url=url; this.parser=parser; this.flag=flag;
            this.headers=Collections.unmodifiableMap(new LinkedHashMap<>(headers));
            this.qualities=Collections.unmodifiableList(new ArrayList<>(qualities));
            this.selectedQuality=selectedQuality; this.startPositionMs=startPositionMs;
            this.format=format; this.description=description; this.click=click==null?"":click; this.rawPayload=rawPayload;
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
            return direct(body,"","",Collections.emptyMap(),single,0,0L,"","","",body);
        }
        JSONObject root;
        try { root=new JSONObject(body); }
        catch(JSONException notObject) {
            try {
                Object decoded=new org.json.JSONTokener(body).nextValue();
                if(decoded instanceof String && isHttpUrl((String)decoded)) {
                    String url=((String)decoded).trim();
                    return direct(url,"","",Collections.emptyMap(),
                            Collections.singletonList(new Quality("默认",url)),0,0L,"","","",body);
                }
            } catch(Exception ignored) { }
            return invalid(body);
        }

        String parser=firstNonEmpty(root,"jx");
        String playUrlDirective=firstNonEmpty(root,"playUrl");
        boolean playUrlUsesParser=playUrlDirective.startsWith("json:")
                || playUrlDirective.startsWith("parse:");
        boolean playUrlUsesWebParser=!playUrlDirective.isEmpty()&&!playUrlUsesParser
                &&isHttpUrl(playUrlDirective);
        if(parser.isEmpty()&&playUrlUsesParser) parser=playUrlDirective;
        else if(parser.isEmpty()&&playUrlUsesWebParser) parser="web:"+playUrlDirective;
        String flag=firstNonEmpty(root,"flag");
        String click=firstNonEmpty(root,"click");
        MediaValue media=parseMediaValue(root.opt("url"));
        if(media.qualities.isEmpty()&&!playUrlUsesParser&&!playUrlUsesWebParser)
            media=parseMediaValue(root.opt("playUrl"));
        boolean needsParser=truthy(root.opt("parse")) || truthy(root.opt("jx"))
                || isHttpUrl(parser) || playUrlUsesParser || playUrlUsesWebParser
                || "1".equals(root.optString("parse","").trim());
        Map<String,String> headers=parseHeaders(root.opt("header"),root.opt("headers"));
        String format=firstNonEmpty(root,"format");
        String description=firstNonEmpty(root,"desc");
        long startPosition=nonNegativeLong(root.opt("position"));
        if(needsParser)
            return new PlayResult(PlayKind.NEEDS_PARSER,"",parser,flag,headers,
                    media.qualities,media.selected, startPosition,format,description,click,body);
        if(media.qualities.isEmpty()) return invalid(body);
        Quality selected=media.qualities.get(media.selected);
        return direct(selected.url,parser,flag,headers,media.qualities,media.selected,
                startPosition,format,description,click,body);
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

    private static final class MediaValue {
        final List<Quality> qualities;
        final int selected;
        MediaValue(List<Quality> qualities,int selected) {
            this.qualities=qualities;
            this.selected=selected;
        }
    }

    private static MediaValue parseMediaValue(Object raw) {
        ArrayList<Quality> qualities=new ArrayList<>();
        int requested=0;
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
                    if(item instanceof JSONObject) addQualityObject(qualities,(JSONObject)item);
                    else if(item instanceof String) addQuality(qualities,"线路 "+(i+1),(String)item);
                }
            }
        } else if(raw instanceof JSONObject) {
            JSONObject object=(JSONObject)raw;
            requested=object.optInt("position",0);
            JSONArray values=object.optJSONArray("values");
            if(values!=null) {
                for(int i=0;i<values.length() && qualities.size()<MAX_QUALITIES;i++) {
                    JSONObject item=values.optJSONObject(i);
                    if(item!=null) addQualityObject(qualities,item);
                }
            }
            if(qualities.isEmpty()) addQuality(qualities,"默认",object.optString("url",""));
        }
        int selected=qualities.isEmpty()?0:Math.max(0,Math.min(requested,qualities.size()-1));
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
                                     String click,String raw) {
        return new PlayResult(PlayKind.DIRECT,url,parser,flag,headers,qualities,
                selected,position,format,description,click,raw);
    }

    private static PlayResult invalid(String raw) {
        return new PlayResult(PlayKind.INVALID,"","","",Collections.emptyMap(),
                Collections.emptyList(),0,0L,"","","",raw);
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
