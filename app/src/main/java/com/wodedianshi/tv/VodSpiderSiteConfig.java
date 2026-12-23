package com.wodedianshi.tv;

import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.ArrayList;
import java.util.List;

/**
 * Parsed, non-executable description of a TVBox type=3 Spider site.
 *
 * This is deliberately separate from VodSourceDefinition: a Spider site is not a CMS URL
 * and must never be silently treated as one. The runtime adapter can consume this descriptor
 * only after the source has passed the user's explicit execution policy.
 */
public final class VodSpiderSiteConfig {
    public final String key;
    public final String name;
    public final String api;
    public final String jar;
    public final String ext;
    public final int timeoutSeconds;
    public final boolean searchable;
    public final boolean quickSearch;
    /** FongMi/TVBox site mutability mode: 0 keep existing, 1 editable, 2 fixed. */
    public final int changeable;
    /** FongMi Site.click override for the selected parser's WebView stage. */
    public final String click;
    public final Map<String,String> headers;
    /** Ordered TVBox top-level parses endpoints inherited by this Spider source. */
    public final List<ParserEndpoint> parsers;
    /** Raw TVBox top-level rules array, retained for the WebView sniffing stage. */
    public final String rulesJson;

    public static final class ParserEndpoint {
        public final String name,url,ext,click;
        public final int type;
        public final List<String> flags;
        public final Map<String,String> headers;
        public ParserEndpoint(String name,String url,int type){
            this(name,url,type,Collections.emptyList(),Collections.emptyMap(),"","");
        }
        public ParserEndpoint(String name,String url,int type,List<String> flags,Map<String,String> headers){
            this(name,url,type,flags,headers,"","");
        }
        public ParserEndpoint(String name,String url,int type,List<String> flags,Map<String,String> headers,String ext){
            this(name,url,type,flags,headers,ext,"");
        }
        public ParserEndpoint(String name,String url,int type,List<String> flags,Map<String,String> headers,String ext,String click){
            this.name=name==null||name.trim().isEmpty()?"解析器":name.trim();
            this.url=url==null?"":url.trim();this.type=type;
            this.ext=ext==null?"":ext.trim();
            this.click=click==null?"":click.trim();
            this.flags=Collections.unmodifiableList(new ArrayList<>(flags==null?Collections.emptyList():flags));
            this.headers=Collections.unmodifiableMap(new LinkedHashMap<>(headers==null?Collections.emptyMap():headers));
        }
    }

    private VodSpiderSiteConfig(String key, String name, String api, String jar, String ext,
                                int timeoutSeconds, boolean searchable, boolean quickSearch, int changeable, String click,
                                Map<String,String> headers,List<ParserEndpoint> parsers,String rulesJson) {
        this.key=key; this.name=name; this.api=api; this.jar=jar; this.ext=ext;
        this.timeoutSeconds=timeoutSeconds; this.searchable=searchable;
        this.quickSearch=quickSearch; this.changeable=normalizeChangeable(changeable);
        this.click=clean(click);
        this.headers=Collections.unmodifiableMap(new LinkedHashMap<>(headers));
        this.parsers=Collections.unmodifiableList(new ArrayList<>(parsers));
        this.rulesJson=rulesJson==null?"":rulesJson;
    }

    public static VodSpiderSiteConfig parse(String json) throws JSONException {
        if(json==null || json.trim().isEmpty()) throw new IllegalArgumentException("empty Spider site");
        return parse(new JSONObject(json));
    }

    public static VodSpiderSiteConfig parse(JSONObject site) {
        return parse(site, "", null);
    }

    /**
     * CatVod config.json may declare one top-level spider JAR shared by every
     * csp_ site. A site-level jar always wins; otherwise inherit that default.
     * Keep the original reference (including optional ;md5; suffix) so the
     * downloader can verify exactly the bytes the config intended.
     */
    public static VodSpiderSiteConfig parse(JSONObject site, String defaultJar) {
        return parse(site, defaultJar, null);
    }

    /** Parse a Spider site while inheriting the config-root TVBox rules array. */
    public static VodSpiderSiteConfig parse(JSONObject site, String defaultJar, org.json.JSONArray topLevelRules) {
        if(site==null) throw new IllegalArgumentException("Spider site is required");
        if(site.optInt("type",-1)!=3)
            throw new IllegalArgumentException("only TVBox type=3 Spider sites are accepted");
        String key=clean(site.optString("key",""));
        String name=clean(site.optString("name",key));
        String api=clean(site.optString("api",""));
        String jar=clean(site.optString("jar",""));
        if(jar.isEmpty()) jar=clean(defaultJar);
        if(key.isEmpty() || key.length()>128 || !key.matches("[A-Za-z0-9_.-]+"))
            throw new IllegalArgumentException("invalid Spider site key");
        if(name.isEmpty() || name.length()>128) throw new IllegalArgumentException("invalid Spider site name");
        if(api.isEmpty() || api.length()>2048) throw new IllegalArgumentException("invalid Spider api");
        validateReference(api, "api");
        if(!jar.isEmpty()) validateReference(jar, "jar");
        Object rawExt=site.opt("ext");
        String ext=rawExt==null || rawExt==JSONObject.NULL ? "" :
                (rawExt instanceof JSONObject || rawExt instanceof org.json.JSONArray
                        ? rawExt.toString() : String.valueOf(rawExt));
        if(ext.length()>8192) throw new IllegalArgumentException("Spider ext exceeds 8 KiB");
        int timeout=site.optInt("timeout",15);
        timeout=Math.max(1,Math.min(30,timeout));
        boolean searchable=site.optInt("searchable",1)!=0;
        boolean quick=site.optInt("quickSearch",1)!=0;
        int changeable=normalizeChangeable(site.optInt("changeable",1));
        String click=clean(site.optString("click",""));
        return new VodSpiderSiteConfig(key,name,api,jar,ext,timeout,searchable,quick,changeable,click,
                parseHeaders(site.opt("header")),parseParsers(site.optJSONArray("parses")),
                (topLevelRules==null?site.optJSONArray("rules"):topLevelRules)==null?"":
                        (topLevelRules==null?site.optJSONArray("rules"):topLevelRules).toString());
    }

    /** Ordered parser candidates from TVBox config.json; only HTTP(S) endpoints are retained. */
    public static List<ParserEndpoint> parseParsers(org.json.JSONArray raw) {
        ArrayList<ParserEndpoint> result=new ArrayList<>();
        if(raw==null)return result;
        for(int i=0;i<raw.length()&&result.size()<32;i++){
            JSONObject item=raw.optJSONObject(i);if(item==null)continue;
            int type=item.optInt("type",0);
            String url=clean(item.optString("url",""));
            // TVBox parser types 0/1 use HTTP endpoints; 2/3 use a JAR parser
            // class suffix; type 4 is the built-in aggregate resolver.
            if(type==0||type==1){
                if(!isHttpUrl(url.replace("{url}","placeholder").replace("%s","placeholder"))
                        &&!isRelativeConfigReference(url))continue;
            }else if(type==2||type==3){
                if(!url.matches("[A-Za-z0-9_$.-]{1,128}"))continue;
            }else if(type==4){
                if(!url.isEmpty()&&!isHttpUrl(url.replace("{url}","placeholder").replace("%s","placeholder"))
                        &&!isRelativeConfigReference(url))continue;
            }else continue;
            String name=clean(item.optString("name","解析器 "+(i+1)));
            Object rawExt=item.opt("ext");
            String extText=rawExt==null||rawExt==JSONObject.NULL?"":rawExt.toString();
            if(extText.length()>16384)extText="";
            JSONObject ext=rawExt instanceof JSONObject?(JSONObject)rawExt:null;
            ArrayList<String> flags=new ArrayList<>();
            if(ext!=null){
                org.json.JSONArray flagArray=ext.optJSONArray("flag");
                if(flagArray!=null)for(int n=0;n<flagArray.length()&&flags.size()<64;n++){
                    String flag=clean(flagArray.optString(n,""));
                    if(!flag.isEmpty()&&!flags.contains(flag))flags.add(flag);
                }
            }
            result.add(new ParserEndpoint(name,url,type,flags,
                    parseHeaders(item.opt("header"),ext==null?null:ext.opt("header")),extText,
                    item.optString("click","")));
        }
        return result;
    }

    public VodSpiderSiteConfig withParsers(List<ParserEndpoint> candidates) {
        return new VodSpiderSiteConfig(key,name,api,jar,ext,timeoutSeconds,
                searchable,quickSearch,changeable,click,headers,candidates==null?Collections.emptyList():candidates,rulesJson);
    }

    private static boolean isRelativeConfigReference(String value) {
        return value!=null&&(value.startsWith("./")||value.startsWith("../"));
    }

    private static boolean isHttpUrl(String value) {
        try {
            URI uri=URI.create(value);
            String scheme=uri.getScheme();
            return uri.getHost()!=null&&uri.getUserInfo()==null
                    &&("http".equalsIgnoreCase(scheme)||"https".equalsIgnoreCase(scheme));
        } catch(RuntimeException invalid) { return false; }
    }

    private static void validateReference(String value,String field) {
        if(value.startsWith("./") || value.startsWith("../")) return;
        if(value.matches("[A-Za-z_$][A-Za-z0-9_$]*")) return; // Java/JAR Spider class name
        try {
            URI uri=URI.create(value);
            String scheme=uri.getScheme();
            if(uri.getHost()==null || uri.getUserInfo()!=null
                    || !("https".equalsIgnoreCase(scheme)||"http".equalsIgnoreCase(scheme)))
                throw new IllegalArgumentException("Spider "+field+" must be a relative reference or HTTP(S)");
        } catch(RuntimeException invalid) {
            throw new IllegalArgumentException("invalid Spider "+field+" reference",invalid);
        }
    }

    private static Map<String,String> parseHeaders(Object... values) {
        LinkedHashMap<String,String> result=new LinkedHashMap<>();
        if(values==null)return result;
        for(Object raw:values){
            JSONObject object=raw instanceof JSONObject?(JSONObject)raw:null;
            if(object==null && raw instanceof String) {
                try { object=new JSONObject((String)raw); } catch(JSONException ignored) { }
            }
            if(object==null)continue;
            org.json.JSONArray names=object.names();
            if(names==null)continue;
            for(int i=0;i<names.length() && result.size()<32;i++) {
                String name=clean(names.optString(i,""));
                String value=clean(object.optString(name,""));
                if(name.isEmpty() || name.length()>128 || value.length()>4096
                        || !name.matches("[-A-Za-z0-9!#$%&'*+.^_|~]+")
                        || hasControl(name) || hasControl(value)) continue;
                String previous=null;
                for(String existing:result.keySet())
                    if(existing.equalsIgnoreCase(name)){previous=existing;break;}
                if(previous!=null)result.remove(previous);
                result.put(name,value);
            }
        }
        return result;
    }

    /** Returns the same descriptor with a resolved shared/site JAR reference. */
    /** Preserve Spider metadata while associating it with its source repository. */
    public VodSpiderSiteConfig withName(String repositoryName) {
        String prefix=repositoryName==null||repositoryName.trim().isEmpty()?"":repositoryName.trim()+" · ";
        return new VodSpiderSiteConfig(key,prefix+name,api,jar,ext,timeoutSeconds,
                searchable,quickSearch,changeable,click,headers,parsers,rulesJson);
    }

    public VodSpiderSiteConfig withJar(String resolvedJar) {
        return new VodSpiderSiteConfig(key,name,api,resolvedJar,ext,timeoutSeconds,
                searchable,quickSearch,changeable,click,headers,parsers,rulesJson);
    }

    /** Returns the same descriptor with a config-relative script/API URL resolved. */
    public VodSpiderSiteConfig withApi(String resolvedApi) {
        return new VodSpiderSiteConfig(key,name,resolvedApi,jar,ext,timeoutSeconds,
                searchable,quickSearch,changeable,click,headers,parsers,rulesJson);
    }

    /** Stable, non-executable descriptor snapshot for the separate Spider registry. */
    public JSONObject toJson(boolean enabled) throws JSONException {
        JSONObject object = new JSONObject().put("type", 3).put("key", key).put("name", name)
                .put("api", api).put("jar", jar).put("ext", ext)
                .put("timeout", timeoutSeconds).put("searchable", searchable)
                .put("quickSearch", quickSearch).put("changeable", changeable)
                .put("click", click).put("enabled", enabled);
        JSONObject headerObject = new JSONObject();
        for (Map.Entry<String,String> entry : headers.entrySet())
            headerObject.put(entry.getKey(), entry.getValue());
        object.put("header", headerObject);
        org.json.JSONArray parserArray=new org.json.JSONArray();
        for(ParserEndpoint parser:parsers) {
            JSONObject ext=new JSONObject();
            org.json.JSONArray flags=new org.json.JSONArray();
            for(String flag:parser.flags)flags.put(flag);
            ext.put("flag",flags);
            JSONObject parserHeaders=new JSONObject();
            for(Map.Entry<String,String> entry:parser.headers.entrySet())
                parserHeaders.put(entry.getKey(),entry.getValue());
            ext.put("header",parserHeaders);
            parserArray.put(new JSONObject().put("name",parser.name).put("url",parser.url)
                    .put("type",parser.type).put("click",parser.click)
                    .put("ext",parser.ext.isEmpty()?ext:new org.json.JSONTokener(parser.ext).nextValue()));
        }
        object.put("parses",parserArray);
        if(!rulesJson.isEmpty()) object.put("rules",new org.json.JSONArray(rulesJson));
        return object;
    }

    private static int normalizeChangeable(int value) { return value>=0 && value<=2 ? value : 1; }

    private static String clean(String value) { return value==null?"":value.trim(); }
    private static boolean hasControl(String value) {
        for(int i=0;i<value.length();i++) if(Character.isISOControl(value.charAt(i))) return true;
        return false;
    }
}
