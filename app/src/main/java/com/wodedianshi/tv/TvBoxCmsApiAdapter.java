package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URI;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Builds and parses the common TVBox CMS vod API protocol.
 *
 * This adapter handles data-only CMS endpoints (ac=list, ac=videolist,
 * ac=detail). It does not execute remote scripts, spiders or player code.
 */
public final class TvBoxCmsApiAdapter {
    public static final int MAX_PAGE_SIZE = 100;
    public static final int MAX_ITEMS = 500;
    public static final int MAX_PLAY_LINES = 32;
    public static final int MAX_EPISODES_PER_LINE = 500;

    public static final class VodItem {
        public final String id, name, poster, remarks, year, area, category, content;
        public final List<PlayLine> playLines;

        VodItem(String id, String name, String poster, String remarks, String year,
                String area, String category, String content, List<PlayLine> playLines) {
            this.id=id; this.name=name; this.poster=poster; this.remarks=remarks;
            this.year=year; this.area=area; this.category=category; this.content=content;
            this.playLines=Collections.unmodifiableList(new ArrayList<>(playLines));
        }
    }

    public static final class PlayLine {
        public final String sourceName;
        public final List<Episode> episodes;
        PlayLine(String sourceName, List<Episode> episodes) {
            this.sourceName=sourceName;
            this.episodes=Collections.unmodifiableList(new ArrayList<>(episodes));
        }
    }

    public static final class Episode {
        public final String name, url;
        Episode(String name, String url) { this.name=name; this.url=url; }
    }

    private TvBoxCmsApiAdapter() {}

    public static String buildListUrl(String api, int page, int pageSize) {
        return buildUrl(api, "list", Math.max(1,page), Math.max(1,Math.min(MAX_PAGE_SIZE,pageSize)), "", "");
    }

    public static String buildSearchUrl(String api, String keyword, int page, int pageSize) {
        String query=safe(keyword);
        if(query.isEmpty()) throw new IllegalArgumentException("搜索关键词不能为空");
        return buildUrl(api, "videolist", Math.max(1,page),
                Math.max(1,Math.min(MAX_PAGE_SIZE,pageSize)), "wd", query);
    }

    public static String buildDetailUrl(String api, String vodId) {
        String id=safe(vodId);
        if(id.isEmpty() || id.length()>128) throw new IllegalArgumentException("影片 ID 无效");
        return buildUrl(api, "detail", 1, 1, "ids", id);
    }

    private static String buildUrl(String rawApi, String action, int page, int size,
                                   String filterName, String filterValue) {
        String base=safe(rawApi);
        URI uri;
        try { uri=URI.create(base); }
        catch(RuntimeException invalid) { throw new IllegalArgumentException("API 地址无效"); }
        String scheme=uri.getScheme();
        if(scheme==null || !("http".equalsIgnoreCase(scheme)||"https".equalsIgnoreCase(scheme))
                || uri.getHost()==null || uri.getUserInfo()!=null)
            throw new IllegalArgumentException("API 必须是有效的 HTTP/HTTPS 地址");

        String path=uri.getRawPath()==null?"":uri.getRawPath();
        if(!path.endsWith("/")) path+="/";
        if(!path.toLowerCase(java.util.Locale.ROOT).endsWith("/provide/vod/"))
            path+="provide/vod/";
        StringBuilder result=new StringBuilder();
        result.append(scheme.toLowerCase(java.util.Locale.ROOT)).append("://")
                .append(uri.getRawAuthority()).append(path);
        StringBuilder query=new StringBuilder();
        // CMS endpoints are frequently supplied with authentication or tenant
        // parameters. Preserve those opaque parameters while replacing protocol
        // parameters that this adapter owns, avoiding duplicate ac/pg/etc keys.
        String rawQuery=uri.getRawQuery();
        if(rawQuery!=null && !rawQuery.isEmpty()) {
            for(String parameter:rawQuery.split("&",-1)) {
                if(parameter.isEmpty() || isAdapterParameter(parameter)) continue;
                if(query.length()>0) query.append('&');
                query.append(parameter);
            }
        }
        appendQueryParameter(query,"ac",action);
        appendQueryParameter(query,"pg",String.valueOf(page));
        appendQueryParameter(query,"pagesize",String.valueOf(size));
        if(!filterName.isEmpty()) appendQueryParameter(query,filterName,encode(filterValue));
        return result.append('?').append(query).toString();
    }

    private static void appendQueryParameter(StringBuilder query,String name,String value) {
        if(query.length()>0) query.append('&');
        query.append(name).append('=').append(value);
    }

    private static boolean isAdapterParameter(String rawParameter) {
        int separator=rawParameter.indexOf('=');
        String rawName=separator<0?rawParameter:rawParameter.substring(0,separator);
        try {
            String name=java.net.URLDecoder.decode(rawName,"UTF-8");
            return "ac".equalsIgnoreCase(name) || "pg".equalsIgnoreCase(name)
                    || "pagesize".equalsIgnoreCase(name) || "wd".equalsIgnoreCase(name)
                    || "ids".equalsIgnoreCase(name);
        } catch(Exception malformed) {
            // Keep unknown/malformed opaque parameters rather than silently
            // dropping a provider's authentication material.
            return false;
        }
    }

    public static List<VodItem> parseResponse(String rawJson) {
        if(rawJson==null || rawJson.trim().isEmpty() || rawJson.length()>4*1024*1024)
            return Collections.emptyList();
        JSONObject root;
        try { root=new JSONObject(rawJson); }
        catch(org.json.JSONException | RuntimeException malformed) {
            return Collections.emptyList();
        }
        JSONObject data=root.optJSONObject("data");
        JSONArray list=root.optJSONArray("list");
        if(list==null && data!=null) list=data.optJSONArray("list");
        if(list==null) return Collections.emptyList();

        ArrayList<VodItem> result=new ArrayList<>();
        int count=Math.min(list.length(),MAX_ITEMS);
        for(int i=0;i<count;i++) {
            JSONObject item=list.optJSONObject(i);
            if(item==null) continue;
            String id=field(item,"vod_id","id");
            String name=field(item,"vod_name","name","title");
            if(id.isEmpty() || name.isEmpty()) continue;
            result.add(new VodItem(id,name,
                    field(item,"vod_pic","pic","poster"),
                    field(item,"vod_remarks","remarks"),
                    field(item,"vod_year","year"),
                    field(item,"vod_area","area"),
                    field(item,"type_name","vod_type","category"),
                    field(item,"vod_content","content","description"),
                    parsePlayLines(item.optString("vod_play_from",""),
                            item.optString("vod_play_url",""))));
        }
        return Collections.unmodifiableList(result);
    }

    static List<PlayLine> parsePlayLines(String rawNames, String rawUrls) {
        String[] names=safe(rawNames).split("\\$\\$\\$",-1);
        String[] lines=safe(rawUrls).split("\\$\\$\\$",-1);
        ArrayList<PlayLine> result=new ArrayList<>();
        int count=Math.min(Math.min(names.length,lines.length),MAX_PLAY_LINES);
        for(int i=0;i<count;i++) {
            ArrayList<Episode> episodes=new ArrayList<>();
            String[] entries=lines[i].split("#",-1);
            for(int j=0;j<entries.length && j<MAX_EPISODES_PER_LINE;j++) {
                String entry=entries[j].trim();
                if(entry.isEmpty()) continue;
                int split=entry.indexOf('$');
                String episodeName=split>=0?entry.substring(0,split).trim():"第"+(j+1)+"集";
                String url=split>=0?entry.substring(split+1).trim():entry;
                if(episodeName.isEmpty()) episodeName="第"+(j+1)+"集";
                if(isPlayableHttpUrl(url)) episodes.add(new Episode(episodeName,url));
            }
            if(!episodes.isEmpty()) {
                String name=names[i].trim();
                result.add(new PlayLine(name.isEmpty()?"线路"+(i+1):name,episodes));
            }
        }
        return Collections.unmodifiableList(result);
    }

    private static boolean isPlayableHttpUrl(String value) {
        try {
            URI uri=URI.create(value);
            String scheme=uri.getScheme();
            return scheme!=null && ("http".equalsIgnoreCase(scheme)
                    || "https".equalsIgnoreCase(scheme))
                    && uri.getHost()!=null && uri.getUserInfo()==null;
        } catch(RuntimeException invalid) { return false; }
    }

    private static String field(JSONObject object,String... keys) {
        for(String key:keys) {
            String value=safe(object.optString(key,""));
            if(!value.isEmpty() && !"null".equalsIgnoreCase(value)) return value;
        }
        return "";
    }

    private static String encode(String value) {
        try { return URLEncoder.encode(value,"UTF-8"); }
        catch(Exception impossible) { throw new IllegalStateException(impossible); }
    }

    private static String safe(String value) { return value==null?"":value.trim(); }
}
