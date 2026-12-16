package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Strict adapter for the JSON contract returned by TVBox Spider detail/player methods. */
public final class VodSpiderProtocol {
    public enum PlayKind { DIRECT, NEEDS_PARSER, INVALID }

    public static final class PlayResult {
        public final PlayKind kind;
        public final String url;
        public final String parser;
        public final String flag;
        public final Map<String,String> headers;
        private PlayResult(PlayKind kind,String url,String parser,String flag,Map<String,String> headers) {
            this.kind=kind;this.url=url;this.parser=parser;this.flag=flag;
            this.headers=Collections.unmodifiableMap(new LinkedHashMap<>(headers));
        }
    }

    private VodSpiderProtocol() {}

    /**
     * TVBox playerContent normally returns {parse, playUrl, url, header}.
     * Parser-required results are represented explicitly; never mistake a VIP page for media.
     */
    public static PlayResult parsePlayerContent(String payload) throws JSONException {
        if(payload==null || payload.trim().isEmpty())
            return invalid();
        String body=payload.trim();
        if(isHttpUrl(body))
            return new PlayResult(PlayKind.DIRECT,body,"","",Collections.emptyMap());
        JSONObject root;
        try { root=new JSONObject(body); }
        catch(JSONException notObject) {
            // Some Spider implementations return a JSON string containing the URL.
            try {
                Object decoded=new org.json.JSONTokener(body).nextValue();
                if(decoded instanceof String && isHttpUrl((String)decoded))
                    return new PlayResult(PlayKind.DIRECT,((String)decoded).trim(),"","",Collections.emptyMap());
            } catch(Exception ignored) { }
            return invalid();
        }
        String url=firstNonEmpty(root,"url","playUrl");
        String parse=firstNonEmpty(root,"jx","parse");
        String flag=firstNonEmpty(root,"flag");
        boolean needsParser=truthy(root.opt("parse")) || truthy(root.opt("jx"))
                || isHttpUrl(parse) || "1".equals(root.optString("parse","").trim());
        Map<String,String> headers=parseHeaders(root.opt("header"));
        if(!needsParser && isHttpUrl(url))
            return new PlayResult(PlayKind.DIRECT,url.trim(),"",flag,headers);
        if(needsParser)
            return new PlayResult(PlayKind.NEEDS_PARSER,"",parse,flag,headers);
        return invalid();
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

    private static PlayResult invalid() {
        return new PlayResult(PlayKind.INVALID,"","","",Collections.emptyMap());
    }
    private static String firstNonEmpty(JSONObject o,String... keys) {
        for(String key:keys) {
            Object value=o.opt(key);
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
    private static Map<String,String> parseHeaders(Object raw) {
        JSONObject object=raw instanceof JSONObject?(JSONObject)raw:null;
        if(object==null && raw instanceof String) {
            try { object=new JSONObject((String)raw); } catch(JSONException ignored) { }
        }
        if(object==null) return Collections.emptyMap();
        LinkedHashMap<String,String> headers=new LinkedHashMap<>();
        JSONArray names=object.names();
        if(names==null) return headers;
        for(int i=0;i<names.length() && headers.size()<32;i++) {
            String name=names.optString(i,"").trim();
            String value=object.optString(name,"").trim();
            if(name.isEmpty() || name.length()>128 || value.length()>4096
                    || !name.matches("[-A-Za-z0-9!#$%&'*+.^_|~]+")
                    || hasControl(name) || hasControl(value)) continue;
            headers.put(name,value);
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
