package com.wodedianshi.tv;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Persistent registry for top-level TVBox/FongMi depot configurations. */
public final class VodDepotRegistryStore {
    private static final String KEY = "vod_depot_registry_v1";
    private static final Object LOCK = new Object();

    public static final class Depot {
        public final String id, name, url;
        public final boolean enabled;
        public final int cmsSiteCount, spiderSiteCount;
        public final long importedAtMs;
        public final List<String> sourceIds, spiderIdentities;

        Depot(String id, String name, String url, boolean enabled, int cmsSiteCount,
              int spiderSiteCount, long importedAtMs, List<String> sourceIds,
              List<String> spiderIdentities) {
            this.id=clean(id); this.name=clean(name); this.url=clean(url); this.enabled=enabled;
            this.cmsSiteCount=Math.max(0,cmsSiteCount); this.spiderSiteCount=Math.max(0,spiderSiteCount);
            this.importedAtMs=Math.max(0L,importedAtMs);
            this.sourceIds=immutableUnique(sourceIds); this.spiderIdentities=immutableUnique(spiderIdentities);
        }
        public Depot withEnabled(boolean value) {
            return new Depot(id,name,url,value,cmsSiteCount,spiderSiteCount,importedAtMs,sourceIds,spiderIdentities);
        }
    }

    public static final class Snapshot {
        public final boolean readable;
        public final List<Depot> depots;
        Snapshot(boolean readable,List<Depot> depots) {
            this.readable=readable; this.depots=Collections.unmodifiableList(new ArrayList<>(depots));
        }
    }

    private VodDepotRegistryStore() {}

    public static String stableId(String rawUrl) {
        String normalized=normalizeUrl(rawUrl);
        try {
            byte[] digest=MessageDigest.getInstance("SHA-256").digest(normalized.getBytes(StandardCharsets.UTF_8));
            StringBuilder out=new StringBuilder("depot:");
            for(int i=0;i<12;i++)out.append(String.format(Locale.ROOT,"%02x",digest[i]));
            return out.toString();
        } catch(Exception impossible) { throw new IllegalStateException(impossible); }
    }

    public static String normalizeUrl(String rawUrl) {
        if(rawUrl==null||rawUrl.trim().isEmpty())throw new IllegalArgumentException("empty depot URL");
        URI uri=URI.create(rawUrl.trim()).normalize();
        String scheme=uri.getScheme();
        if(uri.getHost()==null||uri.getUserInfo()!=null
                ||!("http".equalsIgnoreCase(scheme)||"https".equalsIgnoreCase(scheme)))
            throw new IllegalArgumentException("depot URL must be public HTTP(S)");
        return uri.toASCIIString();
    }

    static Snapshot decode(String stored) {
        LinkedHashMap<String,Depot> unique=new LinkedHashMap<>();
        try {
            JSONArray rows=stored==null?new JSONArray():new JSONArray(stored);
            for(int i=0;i<rows.length();i++) {
                JSONObject row=rows.optJSONObject(i); if(row==null)return unreadable();
                String url=normalizeUrl(row.optString("url",""));
                String id=stableId(url);
                if(!id.equals(row.optString("id",id)))return unreadable();
                String name=clean(row.optString("name","")); if(name.isEmpty())name=url;
                Depot depot=new Depot(id,name,url,row.optBoolean("enabled",true),
                        row.optInt("cmsSiteCount",0),row.optInt("spiderSiteCount",0),
                        row.optLong("importedAtMs",0L),readStrings(row.optJSONArray("sourceIds")),
                        readStrings(row.optJSONArray("spiderIdentities")));
                if(unique.put(id,depot)!=null)return unreadable();
            }
            return new Snapshot(true,new ArrayList<>(unique.values()));
        } catch(Exception invalid) { return unreadable(); }
    }

    private static List<String> readStrings(JSONArray array) {
        ArrayList<String> values=new ArrayList<>();
        if(array!=null)for(int i=0;i<array.length()&&values.size()<512;i++){
            String value=clean(array.optString(i,""));
            if(!value.isEmpty()&&!values.contains(value))values.add(value);
        }
        return values;
    }

    private static List<String> immutableUnique(List<String> input) {
        LinkedHashSet<String> values=new LinkedHashSet<>();
        if(input!=null)for(String value:input){String clean=clean(value);if(!clean.isEmpty()&&values.size()<512)values.add(clean);}
        return Collections.unmodifiableList(new ArrayList<>(values));
    }

    private static Snapshot unreadable(){return new Snapshot(false,Collections.emptyList());}

    static Snapshot merge(Snapshot current,Depot incoming) {
        if(current==null||!current.readable||incoming==null)return unreadable();
        LinkedHashMap<String,Depot> merged=new LinkedHashMap<>();
        for(Depot depot:current.depots)merged.put(depot.id,depot);
        Depot old=merged.get(incoming.id);
        if(old!=null)incoming=new Depot(incoming.id,incoming.name.isEmpty()?old.name:incoming.name,
                incoming.url,old.enabled,incoming.cmsSiteCount,incoming.spiderSiteCount,
                incoming.importedAtMs,incoming.sourceIds,incoming.spiderIdentities);
        merged.put(incoming.id,incoming);
        return new Snapshot(true,new ArrayList<>(merged.values()));
    }

    /** Record only after the complete depot expansion has finished. */
    public static boolean recordImport(Context context,String name,String url,
                                       List<VodSourceDefinition> sources,
                                       List<VodSpiderSiteConfig> spiders,long importedAtMs) {
        if(context==null)return false;
        try {
            String normalized=normalizeUrl(url);
            ArrayList<String> sourceIds=new ArrayList<>();
            if(sources!=null)for(VodSourceDefinition source:sources)if(source!=null)sourceIds.add(source.id);
            ArrayList<String> spiderIds=new ArrayList<>();
            if(spiders!=null)for(VodSpiderSiteConfig site:spiders)if(site!=null)
                spiderIds.add(VodSpiderRegistryStore.identity(site.key,site.api,site.jar));
            String display=clean(name);
            if(display.isEmpty())display=URI.create(normalized).getHost();
            Depot incoming=new Depot(stableId(normalized),display,normalized,true,
                    sourceIds.size(),spiderIds.size(),importedAtMs,sourceIds,spiderIds);
            synchronized(LOCK){
                Snapshot next=merge(read(context),incoming);
                return next.readable&&write(context,next.depots);
            }
        }catch(Exception invalid){return false;}
    }

    public static Snapshot read(Context context) {
        if(context==null)return unreadable();
        try{
            String stored=com.wodedianshi.tv.db.RoomDatabaseProvider.get(
                    context.getApplicationContext()).appStateDao().getValue(KEY);
            return decode(stored);
        }catch(Exception failure){return unreadable();}
    }

    public static List<Depot> load(Context context) {
        Snapshot snapshot=read(context);return snapshot.readable?snapshot.depots:Collections.emptyList();
    }

    /** A source remains active while at least one owning depot remains enabled. */
    public static boolean setEnabled(Context context,String depotId,boolean enabled) {
        if(context==null||clean(depotId).isEmpty())return false;
        synchronized(LOCK){
            Snapshot current=read(context);if(!current.readable)return false;
            ArrayList<Depot> next=new ArrayList<>();Depot target=null;
            for(Depot depot:current.depots){
                Depot updated=depot.id.equals(depotId)?depot.withEnabled(enabled):depot;
                if(depot.id.equals(depotId))target=updated;
                next.add(updated);
            }
            if(target==null||!write(context,next))return false;
            for(String sourceId:allIds(next,false)){
                boolean shouldEnable=isReferencedByEnabledDepot(next,sourceId,false);
                VodSourceRegistryStore.setEnabled(context,sourceId,shouldEnable);
            }
            for(String identity:allIds(next,true)){
                boolean shouldEnable=isReferencedByEnabledDepot(next,identity,true);
                String[] parts=identity.split("\\|",3);
                if(parts.length==3)VodSpiderRegistryStore.setEnabled(context,parts[0],parts[1],parts[2],shouldEnable);
            }
            return true;
        }
    }

    /** Removes the depot record only; imported sites are retained as ordinary sources. */
    public static boolean remove(Context context,String depotId) {
        if(context==null||clean(depotId).isEmpty())return false;
        synchronized(LOCK){
            Snapshot current=read(context);if(!current.readable)return false;
            ArrayList<Depot> next=new ArrayList<>();boolean removed=false;
            for(Depot depot:current.depots){if(depot.id.equals(depotId))removed=true;else next.add(depot);}
            if(!removed||!write(context,next))return false;
            for(String sourceId:allIds(current.depots,false)){
                if(!isReferencedByAnyDepot(next,sourceId,false)){
                    // Do not delete an imported site: it may also have been added independently.
                    VodSourceRegistryStore.setEnabled(context,sourceId,true);
                }else{
                    VodSourceRegistryStore.setEnabled(context,sourceId,isReferencedByEnabledDepot(next,sourceId,false));
                }
            }
            for(String identity:allIds(current.depots,true)){
                String[] parts=identity.split("\\|",3);if(parts.length!=3)continue;
                if(!isReferencedByAnyDepot(next,identity,true))
                    VodSpiderRegistryStore.setEnabled(context,parts[0],parts[1],parts[2],true);
                else VodSpiderRegistryStore.setEnabled(context,parts[0],parts[1],parts[2],
                        isReferencedByEnabledDepot(next,identity,true));
            }
            return true;
        }
    }

    private static List<String> allIds(List<Depot> depots,boolean spider) {
        LinkedHashSet<String> ids=new LinkedHashSet<>();
        for(Depot depot:depots)ids.addAll(spider?depot.spiderIdentities:depot.sourceIds);
        return new ArrayList<>(ids);
    }
    private static boolean isReferencedByEnabledDepot(List<Depot> depots,String id,boolean spider) {
        for(Depot depot:depots)if(depot.enabled&&(spider?depot.spiderIdentities:depot.sourceIds).contains(id))return true;
        return false;
    }
    private static boolean isReferencedByAnyDepot(List<Depot> depots,String id,boolean spider) {
        for(Depot depot:depots)if((spider?depot.spiderIdentities:depot.sourceIds).contains(id))return true;
        return false;
    }

    private static boolean write(Context context,List<Depot> depots) {
        try{
            JSONArray rows=new JSONArray();
            for(Depot depot:depots){
                JSONArray sources=new JSONArray(),spiders=new JSONArray();
                for(String id:depot.sourceIds)sources.put(id);
                for(String id:depot.spiderIdentities)spiders.put(id);
                rows.put(new JSONObject().put("id",depot.id).put("name",depot.name)
                        .put("url",depot.url).put("enabled",depot.enabled)
                        .put("cmsSiteCount",depot.cmsSiteCount).put("spiderSiteCount",depot.spiderSiteCount)
                        .put("importedAtMs",depot.importedAtMs).put("sourceIds",sources)
                        .put("spiderIdentities",spiders));
            }
            new com.wodedianshi.tv.db.AppStateEditor(context.getApplicationContext())
                    .putString(KEY,rows.toString()).apply();
            return true;
        }catch(Exception failure){return false;}
    }

    private static String clean(String value){return value==null?"":value.trim();}
}
