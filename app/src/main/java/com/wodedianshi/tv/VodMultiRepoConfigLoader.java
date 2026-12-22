package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * TVBox multi-repository (depot) loader, adapted from the FongMi/TV Depot
 * model and VodConfig.parseDepot flow, with all-repository expansion informed
 * by bkhq/tvbox client config loading (both GPL-3.0).
 *
 * Loads every {name,url} entry in the top-level "urls" array, not merely
 * the first repository. Spider entries remain inert descriptors; this class
 * never downloads or executes remote JAR/JS code.
 */
public final class VodMultiRepoConfigLoader {
    private static final int MAX_REPOSITORIES = 32;
    private static final int MAX_CONFIG_BYTES = 4 * 1024 * 1024;

    public interface Fetcher {
        String get(String url) throws Exception;
    }

    public static final class Result {
        public final List<VodSourceDefinition> sources = new ArrayList<>();
        public final List<VodSpiderSiteConfig> spiders = new ArrayList<>();
        public final List<String> repositories = new ArrayList<>();
        public final List<String> failures = new ArrayList<>();
    }

    private static final class DepotEntry {
        final String name;
        final String url;
        DepotEntry(String name,String url){this.name=name;this.url=url;}
    }

    private VodMultiRepoConfigLoader() {}

    public static boolean isDepot(String text) {
        try {
            JSONObject root=new JSONObject(text==null?"":text.trim());
            JSONArray urls=root.optJSONArray("urls");
            return urls!=null;
        } catch(Exception ignored) { return false; }
    }

    /** Loads all configured repositories, with bounded nested-depot expansion and URL loop protection. */
    public static Result load(String text,String rootUrl,Fetcher fetcher) {
        Result result=new Result();
        if(fetcher==null) {
            result.failures.add("配置读取器不可用");
            return result;
        }
        ArrayList<DepotEntry> queue=new ArrayList<>();
        try {
            JSONObject root=new JSONObject(text==null?"":text.trim());
            String message=root.optString("msg","").trim();
            if(!message.isEmpty()) {
                result.failures.add("配置服务返回错误："+message);
                return result;
            }
            JSONArray urls=root.optJSONArray("urls");
            if(urls==null) {
                result.failures.add("不是 TVBox 多仓配置");
                return result;
            }
            if(urls.length()==0) {
                result.failures.add("多仓列表为空");
                return result;
            }
            appendDepot(urls,"",rootUrl,queue,result.failures);
        } catch(Exception invalid) {
            result.failures.add("多仓索引 JSON 无法解析");
            return result;
        }

        Set<String> visited=new LinkedHashSet<>();
        LinkedHashMap<String,VodSourceDefinition> uniqueSources=new LinkedHashMap<>();
        LinkedHashMap<String,VodSpiderSiteConfig> uniqueSpiders=new LinkedHashMap<>();
        for(int index=0;index<queue.size()&&index<MAX_REPOSITORIES;index++) {
            DepotEntry entry=queue.get(index);
            if(!visited.add(entry.url)) continue;
            try {
                String body=fetcher.get(entry.url);
                if(body==null||body.trim().isEmpty()||body.length()>MAX_CONFIG_BYTES)
                    throw new IllegalArgumentException("配置为空或超过 4 MiB");
                JSONObject config=new JSONObject(body.trim());
                String message=config.optString("msg","").trim();
                if(!message.isEmpty()) throw new IllegalArgumentException("配置服务返回错误："+message);
                JSONArray nested=config.optJSONArray("urls");
                if(nested!=null) {
                    appendDepot(nested,entry.name,entry.url,queue,result.failures);
                    continue;
                }
                String repoName=entry.name.isEmpty()?"仓库 "+(result.repositories.size()+1):entry.name;
                VodSourceImportParser.Result parsed=VodSourceImportParser.parse(body);
                for(VodSourceDefinition source:parsed.sources) {
                    if(source.kind==VodSourceDefinition.Kind.GITHUB_RAW
                            ||source.kind==VodSourceDefinition.Kind.GITHUB_REPOSITORY) continue;
                    VodSourceDefinition labelled=source.withName(repoName+" · "+source.name);
                    uniqueSources.putIfAbsent(labelled.id,labelled);
                }
                List<VodSpiderSiteConfig> spiders=VodSourceImportParser.parseSpiderSites(body,entry.url);
                for(VodSpiderSiteConfig spider:spiders) {
                    VodSpiderSiteConfig labelled=spider.withName(repoName);
                    uniqueSpiders.putIfAbsent(labelled.key+"|"+labelled.api+"|"+labelled.jar,labelled);
                }
                result.repositories.add(repoName);
                for(String rejected:parsed.rejected) {
                    // type=3 is imported into the separate Spider registry above;
                    // do not report a successfully imported Spider as a failed CMS source.
                    if(!spiders.isEmpty() && rejected.contains("TVBox type=3")) continue;
                    result.failures.add(repoName+"："+rejected);
                }
                if(parsed.sources.isEmpty()&&spiders.isEmpty())
                    result.failures.add(repoName+"：未识别到受支持的影视站点");
            } catch(Exception error) {
                result.failures.add((entry.name.isEmpty()?entry.url:entry.name)+"："+safeMessage(error));
            }
        }
        result.sources.addAll(uniqueSources.values());
        result.spiders.addAll(uniqueSpiders.values());
        return result;
    }

    private static void appendDepot(JSONArray urls,String parentName,String baseUrl,
                                    List<DepotEntry> output,List<String> failures) {
        if(output.size()+urls.length()>MAX_REPOSITORIES)
            failures.add("多仓数量超过 "+MAX_REPOSITORIES+" 个，超出部分未展开");
        for(int i=0;i<urls.length()&&output.size()<MAX_REPOSITORIES;i++) {
            // FongMi's Depot bean uses {name,url}; TVBox ecosystems also contain
            // legacy bare strings and {name,api}. Preserve all three wire formats.
            JSONObject item=urls.optJSONObject(i);
            String name="";
            String url="";
            if(item!=null) {
                name=item.optString("name","").trim();
                url=item.optString("url","").trim();
                if(url.isEmpty()) url=item.optString("api","").trim();
            } else {
                Object raw=urls.opt(i);
                if(raw instanceof String) url=((String)raw).trim();
            }
            if(url.isEmpty()) { failures.add("跳过没有地址的仓库："+name); continue; }
            try {
                url=resolveUrl(url,baseUrl);
                if(parentName!=null&&!parentName.isEmpty()) {
                    name=name.isEmpty()?parentName:parentName+" / "+name;
                }
                if(name.isEmpty()) name=url;
                output.add(new DepotEntry(name,url));
            } catch(Exception invalid) {
                failures.add("跳过无效仓库地址："+name);
            }
        }
    }

    private static String resolveUrl(String value,String base) {
        java.net.URI uri=java.net.URI.create(value);
        if(!uri.isAbsolute()) {
            if(base==null||base.trim().isEmpty()) throw new IllegalArgumentException("relative depot URL without base");
            uri=java.net.URI.create(base).resolve(uri);
        }
        String scheme=uri.getScheme();
        if(uri.getHost()==null||uri.getUserInfo()!=null
                ||!("http".equalsIgnoreCase(scheme)||"https".equalsIgnoreCase(scheme)))
            throw new IllegalArgumentException("only HTTP(S) repository URLs are accepted");
        return uri.normalize().toString();
    }

    private static String safeMessage(Exception error) {
        String message=error.getMessage();
        return message==null||message.trim().isEmpty()?"读取失败":message;
    }
}
