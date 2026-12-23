package com.wodedianshi.tv;

import org.json.JSONObject;
import com.google.gson.JsonParser;
import com.wodedianshi.tv.yingshicang.Catalog;
import com.wodedianshi.tv.yingshicang.CatalogBook;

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
        public CatalogBook catalogBook = CatalogBook.empty();
    }

    private static final class DepotEntry {
        final String name;
        final String url;
        final int depth;
        DepotEntry(String name,String url,int depth){this.name=name;this.url=url;this.depth=depth;}
    }

    private VodMultiRepoConfigLoader() {}

    public static boolean isDepot(String text) {
        try {
            JSONObject root=new JSONObject(text==null?"":text.trim());
            return root.optJSONArray("urls")!=null || root.optJSONArray("storeHouse")!=null;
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
            Catalog.Listing listing=Catalog.read(rootUrl,
                    JsonParser.parseString(root.toString()).getAsJsonObject());
            if(!listing.isCatalog()) {
                result.failures.add("不是 TVBox 多仓配置");
                return result;
            }
            if(rootUrl!=null&&!rootUrl.trim().isEmpty())
                result.catalogBook.register(rootUrl,"",listing,System.currentTimeMillis());
            appendEntries(listing.lines(),"",0,queue,result.failures);
            appendEntries(listing.stores(),"",0,queue,result.failures);
            if(queue.isEmpty()) {
                result.failures.add("多仓列表为空或没有有效地址");
                return result;
            }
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
                Catalog.Listing nested=Catalog.read(entry.url,
                        JsonParser.parseString(config.toString()).getAsJsonObject());
                if(rootUrl!=null&&!rootUrl.trim().isEmpty())
                    result.catalogBook.read(rootUrl,entry.url,nested,null);
                if(nested.isCatalog()) {
                    if(entry.depth>=CatalogBook.MAX_DEPTH&&!nested.stores().isEmpty()) {
                        result.failures.add(entry.name+"：仓库嵌套深度超过上限");
                        continue;
                    }
                    appendEntries(nested.lines(),entry.name,entry.depth+1,queue,result.failures);
                    appendEntries(nested.stores(),entry.name,entry.depth+1,queue,result.failures);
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
                if(rootUrl!=null&&!rootUrl.trim().isEmpty())
                    result.catalogBook.read(rootUrl,entry.url,null,safeMessage(error));
                result.failures.add((entry.name.isEmpty()?entry.url:entry.name)+"："+safeMessage(error));
            }
        }
        result.sources.addAll(uniqueSources.values());
        result.spiders.addAll(uniqueSpiders.values());
        return result;
    }

    /** Uses YingShiCang catalog entries and relative-address resolution. */
    private static void appendEntries(List<Catalog.Entry> entries,String parentName,int depth,
                                      List<DepotEntry> output,List<String> failures) {
        for(Catalog.Entry item:entries) {
            if(output.size()>=MAX_REPOSITORIES) {
                failures.add("多仓数量超过 "+MAX_REPOSITORIES+" 个，超出部分未展开");
                return;
            }
            String name=item.name();
            if(parentName!=null&&!parentName.isEmpty()) name=parentName+" / "+name;
            output.add(new DepotEntry(name,item.url(),depth));
        }
    }
    private static String safeMessage(Exception error) {
        String message=error.getMessage();
        return message==null||message.trim().isEmpty()?"读取失败":message;
    }
}
