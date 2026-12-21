package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONObject;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** TVBox-compatible, non-executable URL matching rules for WebView media sniffing. */
public final class VodWebRuleMatcher {
    private final List<Rule> rules;
    private static final class Rule {
        final List<String> hosts, regex, exclude;
        Rule(List<String> hosts,List<String> regex,List<String> exclude){this.hosts=hosts;this.regex=regex;this.exclude=exclude;}
    }
    private VodWebRuleMatcher(List<Rule> rules){this.rules=Collections.unmodifiableList(rules);}
    public static VodWebRuleMatcher fromConfig(String json){
        if(json==null||json.trim().isEmpty())return new VodWebRuleMatcher(Collections.emptyList());
        try {
            String value=json.trim();
            if(value.startsWith("["))return fromArray(new JSONArray(value));
            return fromArray(new JSONObject(value).optJSONArray("rules"));
        } catch(Exception invalid) { return new VodWebRuleMatcher(Collections.emptyList()); }
    }
    public static VodWebRuleMatcher fromArray(JSONArray array){
        ArrayList<Rule> rules=new ArrayList<>();
        if(array==null)return new VodWebRuleMatcher(rules);
        for(int i=0;i<array.length()&&rules.size()<128;i++){
            JSONObject item=array.optJSONObject(i);if(item==null)continue;
            List<String> hosts=strings(item.optJSONArray("hosts"),32), regex=strings(item.optJSONArray("regex"),64), exclude=strings(item.optJSONArray("exclude"),64);
            if(!hosts.isEmpty()&&(!regex.isEmpty()||!exclude.isEmpty()))rules.add(new Rule(hosts,regex,exclude));
        }
        return new VodWebRuleMatcher(rules);
    }
    public boolean matches(String pageUrl,String requestUrl){
        if(!isHttp(requestUrl))return false;
        ArrayList<String> scopeHosts=new ArrayList<>();
        addHost(scopeHosts,pageUrl);
        addHost(scopeHosts,requestUrl);
        addEmbeddedUrlHosts(scopeHosts,requestUrl);
        if(scopeHosts.isEmpty())return false;
        for(Rule rule:rules){
            boolean hostMatched=false;
            for(String scopeHost:scopeHosts)if(matchesAnyHost(rule.hosts,scopeHost)){hostMatched=true;break;}
            if(!hostMatched||matchesAny(rule.exclude,requestUrl))continue;
            if(matchesAny(rule.regex,requestUrl))return true;
        }
        return false;
    }
    public int size(){return rules.size();}
    private static boolean matchesAnyHost(List<String> patterns,String host){
        String normalized=host==null?"":host.trim().toLowerCase(java.util.Locale.ROOT);
        while(normalized.endsWith("."))normalized=normalized.substring(0,normalized.length()-1);
        for(String raw:patterns){
            if(raw==null)continue;
            String pattern=raw.trim().toLowerCase(java.util.Locale.ROOT);
            if(pattern.isEmpty())continue;
            // TVBox uses "*" for rules that apply to every page host.
            if("*".equals(pattern))return true;
            // TVBox rule files commonly use *.example.com. Treat the wildcard
            // as a subdomain matcher while still accepting the apex domain.
            if(pattern.startsWith("*.")){
                String suffix=pattern.substring(2);
                if(normalized.equals(suffix)||normalized.endsWith("."+suffix))return true;
            }else if(normalized.equals(pattern)||normalized.endsWith("."+pattern)
                    ||regex(pattern,normalized))return true;
        }
        return false;
    }
    private static boolean matchesAny(List<String> patterns,String value){
        for(String pattern:patterns)if(value.contains(pattern)||regex(pattern,value))return true;
        return false;
    }
    private static boolean regex(String expression,String value){
        try{return Pattern.compile(expression,Pattern.CASE_INSENSITIVE).matcher(value).find();}
        catch(PatternSyntaxException invalid){return false;}
    }
    private static List<String> strings(JSONArray array,int max){
        if(array==null)return Collections.emptyList();ArrayList<String> result=new ArrayList<>();
        for(int i=0;i<array.length()&&result.size()<max;i++){String value=array.optString(i,"").trim();if(!value.isEmpty()&&value.length()<=2048&&!result.contains(value))result.add(value);}
        return Collections.unmodifiableList(result);
    }
    private static void addHost(List<String> hosts,String value){
        String parsed=host(value);
        if(!parsed.isEmpty()&&!hosts.contains(parsed))hosts.add(parsed);
    }
    /** TVBox rules also scope parser URLs by the host embedded in their url= parameter. */
    private static void addEmbeddedUrlHosts(List<String> hosts,String requestUrl){
        try{
            URI uri=URI.create(requestUrl);
            String query=uri.getRawQuery();
            if(query==null)return;
            for(String pair:query.split("&",32)){
                int split=pair.indexOf('=');
                if(split<0)continue;
                String key=java.net.URLDecoder.decode(pair.substring(0,split),"UTF-8");
                if(!("url".equalsIgnoreCase(key)||"webUrl".equalsIgnoreCase(key)
                        ||"target".equalsIgnoreCase(key)))continue;
                String nested=java.net.URLDecoder.decode(pair.substring(split+1),"UTF-8");
                addHost(hosts,nested);
            }
        }catch(Exception ignored){ }
    }
    private static String host(String value){
        try{URI uri=URI.create(value);return uri.getHost()==null?"":uri.getHost().toLowerCase(java.util.Locale.ROOT);}
        catch(Exception invalid){return "";}
    }
    private static boolean isHttp(String value){
        try{URI uri=URI.create(value);String scheme=uri.getScheme();return uri.getHost()!=null&&("http".equalsIgnoreCase(scheme)||"https".equalsIgnoreCase(scheme));}
        catch(Exception invalid){return false;}
    }
}