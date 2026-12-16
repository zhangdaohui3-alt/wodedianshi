package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONObject;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Safe parser for TVBox type=4 episode IDs and direct HTTP play responses. */
public final class VodT4PlaybackParser {
    private static final int MAX_LINES=32, MAX_EPISODES_PER_LINE=500, MAX_ID_LENGTH=4096, MAX_HEADERS=32;
    public static final class Episode {
        public final String lineName,name,playId;
        Episode(String lineName,String name,String playId){this.lineName=lineName;this.name=name;this.playId=playId;}
        public boolean isDirect(){return isSafeHttpUrl(playId);}
    }
    public static final class PlayResult {
        public final String url;
        public final Map<String,String> headers;
        PlayResult(String url,Map<String,String> headers){this.url=url;this.headers=Collections.unmodifiableMap(new LinkedHashMap<>(headers));}
    }
    private VodT4PlaybackParser(){}
    public static List<Episode> parseEpisodes(String playFrom,String playUrl){
        if(playUrl==null||playUrl.trim().isEmpty())return Collections.emptyList();
        String[] lines=playUrl.split("\\$\\$\\$",-1);
        String[] names=playFrom==null?new String[0]:playFrom.split("\\$\\$\\$",-1);
        ArrayList<Episode> result=new ArrayList<>();
        for(int line=0;line<lines.length&&line<MAX_LINES;line++){
            String lineName=line<names.length?names[line].trim():"";if(lineName.isEmpty())lineName="线路 "+(line+1);
            String[] entries=lines[line].split("#",-1);
            for(int i=0;i<entries.length&&i<MAX_EPISODES_PER_LINE;i++){
                String entry=entries[i].trim();int separator=entry.indexOf('$');
                if(separator<=0||separator>=entry.length()-1)continue;
                String name=entry.substring(0,separator).trim(),id=entry.substring(separator+1).trim();
                if(name.isEmpty()||id.isEmpty()||id.length()>MAX_ID_LENGTH||containsControls(id))continue;
                if(looksLikeScheme(id)&&!isSafeHttpUrl(id))continue;
                result.add(new Episode(lineName,name,id));
                if(result.size()>=MAX_LINES*MAX_EPISODES_PER_LINE)return Collections.unmodifiableList(result);
            }
        }
        return Collections.unmodifiableList(result);
    }
    public static String parsePlayResponse(String payload)throws Exception{return parsePlayResult(payload).url;}
    /** Supports TVBox string, [label,url] array, {values:[{n,v}]} and nested data/result. */
    public static PlayResult parsePlayResult(String payload)throws Exception{
        if(payload==null||payload.trim().isEmpty())throw new IllegalArgumentException("empty T4 play response");
        String body=payload.trim();if(isSafeHttpUrl(body))return new PlayResult(body,Collections.emptyMap());
        JSONObject root=new JSONObject(body),data=root.optJSONObject("data"),result=root.optJSONObject("result");
        // Resolve the media URL owner before inspecting parser markers. A sibling
        // result object must not veto a direct URL selected from data (or vice versa).
        JSONObject urlOwner=firstUrlOwner(data,result,root);
        if(requiresExternal(root)||(urlOwner!=null&&requiresExternal(urlOwner)))
            throw new IllegalArgumentException("T4 response requires an external parser; blocked for safety");
        String url=urlOwner==null?"":urlFromValue(urlOwner.opt("url"));
        if(!isSafeHttpUrl(url))throw new IllegalArgumentException("T4 response did not contain a direct HTTP(S) media URL");
        return new PlayResult(url,firstHeaders(root,urlOwner));
    }
    private static boolean requiresExternal(JSONObject o){
        if(o==null)return false;
        if(truthy(o,"parse")||truthy(o,"parses"))return true;
        Object jx=o.opt("jx");
        if(truthyValue(jx))return true;
        if(jx instanceof String){
            String value=((String)jx).trim();
            return !value.isEmpty()&&!"0".equals(value)&&!"false".equalsIgnoreCase(value)
                    &&!"null".equalsIgnoreCase(value);
        }
        return false;
    }
    private static boolean truthyValue(Object value){
        if(value instanceof Boolean)return (Boolean)value;
        if(value instanceof Number)return ((Number)value).doubleValue()!=0d;
        if(value instanceof String){
            String s=((String)value).trim();
            return !s.isEmpty()&&!"0".equals(s)&&!"false".equalsIgnoreCase(s)
                    &&!"null".equalsIgnoreCase(s);
        }
        return false;
    }
    private static boolean truthy(JSONObject o,String key){
        Object v=o.opt(key);if(v instanceof Boolean)return (Boolean)v;
        if(v instanceof Number)return ((Number)v).intValue()!=0;
        if(v instanceof String){String s=((String)v).trim();return "1".equals(s)||"true".equalsIgnoreCase(s);}
        return false;
    }
    private static JSONObject firstUrlOwner(JSONObject... objects){
        for(JSONObject o:objects){
            if(o==null||!o.has("url"))continue;
            if(isSafeHttpUrl(urlFromValue(o.opt("url"))))return o;
        }
        return null;
    }
    private static String urlFromValue(Object value){
        if(value instanceof String)return ((String)value).trim();
        if(value instanceof JSONArray){
            JSONArray a=(JSONArray)value;
            for(int i=1;i<a.length();i+=2){String s=a.optString(i,"").trim();if(isSafeHttpUrl(s))return s;}
            for(int i=0;i<a.length();i++){String s=a.optString(i,"").trim();if(isSafeHttpUrl(s))return s;}
        }
        if(value instanceof JSONObject){
            JSONObject o=(JSONObject)value;JSONArray a=o.optJSONArray("values");
            if(a!=null)for(int i=0;i<a.length();i++){JSONObject e=a.optJSONObject(i);if(e!=null){String s=e.optString("v",e.optString("url","")).trim();if(isSafeHttpUrl(s))return s;}}
            String s=o.optString("url","").trim();if(isSafeHttpUrl(s))return s;
        }
        return "";
    }
    private static Map<String,String> firstHeaders(JSONObject... objects){
        LinkedHashMap<String,String> merged=new LinkedHashMap<>();
        for(JSONObject o:objects){
            if(o==null)continue;
            mergeHeaderObject(merged,o.opt("header"));
            mergeHeaderObject(merged,o.opt("headers"));
        }
        return Collections.unmodifiableMap(merged);
    }
    /** Merge wrapper and nested playerContent headers; deeper response fields win. */
    private static void mergeHeaderObject(LinkedHashMap<String,String> target,Object raw){
        JSONObject json=raw instanceof JSONObject?(JSONObject)raw:null;
        if(json==null&&raw instanceof String){
            try{json=new JSONObject((String)raw);}catch(Exception ignored){}
        }
        if(json==null)return;
        JSONArray names=json.names();if(names==null)return;
        for(int i=0;i<names.length()&&target.size()<MAX_HEADERS;i++){
            String name=names.optString(i,"").trim(),value=json.optString(name,"").trim();
            if(!validHeader(name,value))continue;
            String previous=null;
            for(String existing:target.keySet()){
                if(existing.equalsIgnoreCase(name)){previous=existing;break;}
            }
            if(previous!=null)target.remove(previous);
            target.put(name,value);
        }
    }
    private static boolean validHeader(String name,String value){
        if(name.isEmpty()||name.length()>128||value.length()>4096||containsControls(name)||containsControls(value))return false;
        for(int i=0;i<name.length();i++){char c=name.charAt(i);if(!(Character.isLetterOrDigit(c)||c=='-'))return false;}
        return true;
    }
    private static boolean looksLikeScheme(String s){
        int colon=s.indexOf(':');if(colon<=0)return false;
        for(int i=0;i<colon;i++){char c=s.charAt(i);if(!(Character.isLetterOrDigit(c)||c=='+'||c=='-'||c=='.'))return false;}
        return true;
    }
    private static boolean containsControls(String s){for(int i=0;i<s.length();i++)if(Character.isISOControl(s.charAt(i)))return true;return false;}
    private static boolean isSafeHttpUrl(String s){
        if(s==null||s.trim().isEmpty())return false;
        try{URI u=URI.create(s.trim());String scheme=u.getScheme();return u.getHost()!=null&&u.getUserInfo()==null&&("http".equalsIgnoreCase(scheme)||"https".equalsIgnoreCase(scheme));}
        catch(RuntimeException e){return false;}
    }
}
