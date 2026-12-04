package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Bounded, non-executing reader for standard TVBox JSON descriptors.
 * It describes sources only; network access and Spider/script execution belong
 * to separate, explicitly authorized runtime components.
 */
public final class TvBoxConfigParser {
    public static final int MAX_CONFIG_CHARS = 2 * 1024 * 1024;
    public static final int MAX_SITES = 500;
    public static final int MAX_LIVE_GROUPS = 100;
    public static final int MAX_LIVE_CHANNELS = 5000;

    private TvBoxConfigParser() {}

    public enum Capability { CMS_XML, CMS_JSON, T4_ENGINE_REQUIRED, SPIDER_ENGINE_REQUIRED, UNSUPPORTED }

    public static final class Site {
        public final String key, name, api, jar, ext;
        public final int type, searchable, quickSearch, filterable;
        public final Capability capability;
        private Site(String key,String name,String api,String jar,String ext,int type,
                     int searchable,int quickSearch,int filterable,Capability capability) {
            this.key=key;this.name=name;this.api=api;this.jar=jar;this.ext=ext;
            this.type=type;this.searchable=searchable;this.quickSearch=quickSearch;
            this.filterable=filterable;this.capability=capability;
        }
        /** The core may call ordinary CMS APIs directly; script engines are never implied. */
        public boolean canSearch() {
            return searchable != 0 && isHttpUrl(api)
                    && (capability == Capability.CMS_XML || capability == Capability.CMS_JSON);
        }
        public boolean requiresPluginRuntime() {
            return capability == Capability.SPIDER_ENGINE_REQUIRED
                    || capability == Capability.T4_ENGINE_REQUIRED;
        }
        public boolean hasJarReference() { return isHttpUrl(jar); }
        /** T4 descriptors commonly put their script URL in api rather than ext. */
        public boolean hasScriptReference() {
            return !ext.isEmpty() || (capability == Capability.T4_ENGINE_REQUIRED
                    && isHttpUrl(api));
        }
    }

    public static final class LiveChannel {
        public final String name;
        public final List<String> urls;
        private LiveChannel(String name,List<String> urls) {
            this.name=name;this.urls=Collections.unmodifiableList(urls);
        }
    }

    public static final class LiveGroup {
        public final String name;
        public final List<LiveChannel> channels;
        private LiveGroup(String name,List<LiveChannel> channels) {
            this.name=name;this.channels=Collections.unmodifiableList(channels);
        }
    }

    public static final class Depot {
        public final String name,url;
        private Depot(String name,String url){this.name=name;this.url=url;}
    }

    public static final class Config {
        public final String spider;
        public final List<Site> sites;
        public final List<LiveGroup> lives;
        public final List<Depot> depots;
        public final int spiderEngineRequiredSites;
        private Config(String spider,List<Site> sites,List<LiveGroup> lives,
                       List<Depot> depots,int required) {
            this.spider=spider;this.sites=Collections.unmodifiableList(sites);
            this.lives=Collections.unmodifiableList(lives);
            this.depots=Collections.unmodifiableList(depots);
            this.spiderEngineRequiredSites=required;
        }
        public int searchableSiteCount() {
            int count=0;for(Site site:sites)if(site.canSearch())count++;return count;
        }
    }

    public static Config parse(String raw) {
        if(raw==null||raw.trim().isEmpty())throw new IllegalArgumentException("TVBox 配置为空");
        if(raw.length()>MAX_CONFIG_CHARS)throw new IllegalArgumentException("TVBox 配置超过 2 MiB 限制");
        try {
            JSONObject root=new JSONObject(raw);
            String spider=root.optString("spider","");
            JSONArray siteArray=root.optJSONArray("sites");
            JSONArray liveArray=root.optJSONArray("lives");
            JSONArray depotArray=root.optJSONArray("urls");
            if(siteArray==null&&liveArray==null&&depotArray==null)
                throw new IllegalArgumentException("未找到 sites、lives 或 urls 配置");
            ArrayList<Site> sites=new ArrayList<>();
            int required=0;
            if(siteArray!=null) {
                if(siteArray.length()>MAX_SITES)throw new IllegalArgumentException("站点数量超过限制");
                for(int i=0;i<siteArray.length();i++) {
                    JSONObject item=siteArray.optJSONObject(i);if(item==null)continue;
                    int type=item.optInt("type",-1);
                    Capability cap=capability(type);
                    if(cap==Capability.SPIDER_ENGINE_REQUIRED)required++;
                    String key=item.optString("key","site-"+i);
                    String name=item.optString("name",key);
                    String siteJar=item.optString("jar","").trim();
                    if(siteJar.isEmpty()&&cap==Capability.SPIDER_ENGINE_REQUIRED)siteJar=spider;
                    sites.add(new Site(key,name,item.optString("api",""),
                            siteJar,item.optString("ext",""),type,
                            item.optInt("searchable",0),item.optInt("quickSearch",0),
                            item.optInt("filterable",0),cap));
                }
            }
            ArrayList<LiveGroup> lives=new ArrayList<>();
            int channelCount=0;
            if(liveArray!=null) {
                if(liveArray.length()>MAX_LIVE_GROUPS)throw new IllegalArgumentException("直播分组数量超过限制");
                for(int i=0;i<liveArray.length();i++) {
                    JSONObject group=liveArray.optJSONObject(i);if(group==null)continue;
                    String groupName=group.optString("group",group.optString("name","直播"));
                    JSONArray channels=group.optJSONArray("channels");
                    ArrayList<LiveChannel> parsedChannels=new ArrayList<>();
                    if(channels!=null)for(int k=0;k<channels.length();k++) {
                        if(++channelCount>MAX_LIVE_CHANNELS)
                            throw new IllegalArgumentException("直播频道数量超过限制");
                        JSONObject channel=channels.optJSONObject(k);if(channel==null)continue;
                        String name=channel.optString("name","");
                        ArrayList<String> urls=new ArrayList<>();
                        JSONArray urlArray=channel.optJSONArray("urls");
                        if(urlArray!=null)for(int n=0;n<urlArray.length();n++) {
                            String url=urlArray.optString(n,"").trim();
                            if(isHttpUrl(url))urls.add(url);
                        }
                        String single=channel.optString("url","").trim();
                        if(urls.isEmpty()&&isHttpUrl(single))urls.add(single);
                        if(!name.isEmpty()&&!urls.isEmpty())
                            parsedChannels.add(new LiveChannel(name,urls));
                    }
                    if(!parsedChannels.isEmpty())lives.add(new LiveGroup(groupName,parsedChannels));
                }
            }
            ArrayList<Depot> depots=new ArrayList<>();
            if(depotArray!=null)for(int i=0;i<depotArray.length();i++) {
                JSONObject depot=depotArray.optJSONObject(i);if(depot==null)continue;
                String url=depot.optString("url","").trim();
                if(isHttpUrl(url))depots.add(new Depot(depot.optString("name","仓库"),url));
            }
            if(sites.isEmpty()&&lives.isEmpty()&&depots.isEmpty())
                throw new IllegalArgumentException("配置中没有可识别的站点、直播频道或仓库地址");
            return new Config(spider,sites,lives,depots,required);
        } catch(IllegalArgumentException e) { throw e; }
        catch(Exception e) { throw new IllegalArgumentException("TVBox JSON 格式无效",e); }
    }

    private static Capability capability(int type) {
        switch(type) {
            case 0:return Capability.CMS_XML;
            case 1:return Capability.CMS_JSON;
            case 3:return Capability.SPIDER_ENGINE_REQUIRED;
            case 4:return Capability.T4_ENGINE_REQUIRED;
            default:return Capability.UNSUPPORTED;
        }
    }

    private static boolean isHttpUrl(String url) {
        return url.startsWith("https://")||url.startsWith("http://");
    }
}
