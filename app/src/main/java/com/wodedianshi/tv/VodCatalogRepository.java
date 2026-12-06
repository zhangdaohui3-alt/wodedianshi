package com.wodedianshi.tv;

import com.wodedianshi.tv.db.VodSourceEntity;
import com.wodedianshi.tv.db.VodSourceStore;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Connects imported, persisted source definitions to bounded CMS search/detail.
 * The repository is deliberately data-only; UI and playback ownership stay in their modules.
 */
public final class VodCatalogRepository {
    public static final class ImportReport {
        public final int saved;
        public final int rejected;
        public final String error;
        ImportReport(int saved,int rejected,String error) {
            this.saved=saved; this.rejected=rejected; this.error=error;
        }
    }

    private final VodSourceStore sourceStore;
    private final TvBoxCmsSourceClient client;
    private final VodSourceHealthTracker healthTracker;
    private final VodM3uPlaylistClient m3uClient;

    public VodCatalogRepository(VodSourceStore sourceStore,TvBoxCmsSourceClient client,
            VodSourceHealthTracker healthTracker) {
        this(sourceStore,client,healthTracker,new VodM3uPlaylistClient());
    }

    public VodCatalogRepository(VodSourceStore sourceStore,TvBoxCmsSourceClient client,
            VodSourceHealthTracker healthTracker,VodM3uPlaylistClient m3uClient) {
        if(sourceStore==null || client==null || m3uClient==null)
            throw new IllegalArgumentException("source store and clients are required");
        this.sourceStore=sourceStore; this.client=client; this.healthTracker=healthTracker;
        this.m3uClient=m3uClient;
        if(this.healthTracker!=null) {
            for(VodSourceEntity row:this.sourceStore.getAll()) {
                this.healthTracker.restorePersisted(row.sourceId,row.consecutiveFailures,
                        row.lastSuccessAtMillis,
                        row.consecutiveFailures>0?row.lastAttemptAtMillis:0L,
                        row.cooldownUntilMillis,
                        row.consecutiveFailures>0?row.lastError:"");
            }
        }
    }

    public ImportReport importTvBoxConfig(String rawConfig,long nowMillis) {
        VodSourceDefinitionParser.Result parsed=VodSourceDefinitionParser.parseTvBoxConfig(rawConfig);
        if(!parsed.isUsable()) return new ImportReport(0,parsed.rejectedCount,parsed.error);
        int saved=sourceStore.importParsed(parsed,nowMillis);
        return new ImportReport(saved,parsed.rejectedCount+(parsed.sources.size()-saved),
                saved==0?"没有来源成功保存":"");
    }

    /** Imports one user-supplied M3U playlist as a persisted, non-executable source. */
    public ImportReport importM3uUrl(String url,String displayName,long nowMillis) {
        VodSourceDefinitionParser.Result parsed=VodSourceDefinitionParser.parseM3uUrl(url,displayName);
        if(!parsed.isUsable())return new ImportReport(0,parsed.rejectedCount,parsed.error);
        int saved=sourceStore.importParsed(parsed,nowMillis);
        return new ImportReport(saved,parsed.rejectedCount+(parsed.sources.size()-saved),
                saved==0?"M3U 来源保存失败":"");
    }

    public VodMultiSourceSearchCoordinator.SearchResult search(
            String keyword,int page,int pageSize,long timeoutMs) {
        List<VodSourceDefinitionParser.Source> sources=enabledCmsSources();
        VodMultiSourceSearchCoordinator.SearchResult result=
                VodMultiSourceSearchCoordinator.search(sources,keyword,page,pageSize,timeoutMs,
                        client::search,healthTracker);
        persistHealthSnapshots();
        return result;
    }

    private void persistHealthSnapshots() {
        if(healthTracker==null) return;
        long now=System.currentTimeMillis();
        for(VodSourceEntity row:sourceStore.getEnabled()) {
            if(!"TVBOX_API".equals(row.sourceKind)) continue;
            VodSourceHealthTracker.Snapshot snapshot=healthTracker.snapshot(row.sourceId);
            long attemptedAt=Math.max(snapshot.lastFailureAtMillis,snapshot.lastSuccessAtMillis);
            if(attemptedAt<=0L) attemptedAt=now;
            sourceStore.recordHealth(row.sourceId,attemptedAt,snapshot.lastSuccessAtMillis,
                    snapshot.consecutiveFailures,snapshot.cooldownUntilMillis,
                    snapshot.lastFailure,now);
        }
    }

    public static final class SearchAndPersistResult {
        public final VodMultiSourceSearchCoordinator.SearchResult searchResult;
        public final int persistedSourceItems;
        SearchAndPersistResult(VodMultiSourceSearchCoordinator.SearchResult result,int count) {
            searchResult=result; persistedSourceItems=count;
        }
    }

    /** Search first, then persist the successful partial results without hiding source failures. */
    public SearchAndPersistResult searchAndPersist(String keyword,int page,int pageSize,
            long timeoutMs,com.wodedianshi.tv.db.VodCatalogStore catalogStore,long nowMillis) {
        if(catalogStore==null) throw new IllegalArgumentException("catalogue store is required");
        VodMultiSourceSearchCoordinator.SearchResult result=search(keyword,page,pageSize,timeoutMs);
        int saved=catalogStore.persist(result,nowMillis);
        return new SearchAndPersistResult(result,saved);
    }

    public List<TvBoxCmsApiAdapter.VodItem> list(String sourceId,int page,int pageSize)
            throws Exception {
        VodSourceDefinitionParser.Source source=requireEnabledCmsSource(sourceId);
        return client.list(source,page,pageSize);
    }

    public List<TvBoxCmsApiAdapter.VodItem> detail(String sourceId,String vodId)
            throws Exception {
        VodSourceDefinitionParser.Source source=requireEnabledCmsSource(sourceId);
        return client.detail(source,vodId);
    }

    public List<VodSourceEntity> getSources() { return sourceStore.getAll(); }

    public boolean setSourceEnabled(String sourceId,boolean enabled,long nowMillis) {
        boolean changed=sourceStore.setEnabled(sourceId,enabled,nowMillis);
        if(changed&&enabled&&healthTracker!=null)healthTracker.reset(sourceId);
        return changed;
    }


    private static final class M3uCompleted {
        final VodSourceDefinitionParser.Source source;
        final List<VodM3uPlaylistClient.Item> items;
        final Exception error;
        M3uCompleted(VodSourceDefinitionParser.Source source,
                List<VodM3uPlaylistClient.Item> items,Exception error){
            this.source=source;this.items=items;this.error=error;
        }
    }

    /** Searches enabled M3U sources with bounded concurrency and a global deadline. */
    public SearchAndPersistResult searchM3uAndPersist(String keyword,
            com.wodedianshi.tv.db.VodCatalogStore catalogStore,long nowMillis) {
        if(catalogStore==null)throw new IllegalArgumentException("catalogue store is required");
        String query=keyword==null?"":keyword.trim();
        if(query.isEmpty())return new SearchAndPersistResult(
                new VodMultiSourceSearchCoordinator.SearchResult(
                        Collections.<VodMultiSourceSearchCoordinator.Movie>emptyList(),
                        Collections.<VodMultiSourceSearchCoordinator.SourceFailure>emptyList(),0,0),0);
        ArrayList<VodSourceDefinitionParser.Source> eligible=new ArrayList<>();
        for(VodSourceEntity row:sourceStore.getEnabled()){
            if(eligible.size()>=12)break;
            if(!"M3U_PLAYLIST".equals(row.sourceKind))continue;
            try{eligible.add(restore(row));}catch(IllegalArgumentException invalid){ }
        }
        ArrayList<VodMultiSourceSearchCoordinator.Movie> movies=new ArrayList<>();
        ArrayList<VodMultiSourceSearchCoordinator.SourceFailure> failures=new ArrayList<>();
        if(eligible.isEmpty()){
            VodMultiSourceSearchCoordinator.SearchResult empty=
                    new VodMultiSourceSearchCoordinator.SearchResult(movies,failures,0,0);
            return new SearchAndPersistResult(empty,0);
        }
        java.util.concurrent.ExecutorService executor=
                java.util.concurrent.Executors.newFixedThreadPool(Math.min(4,eligible.size()));
        java.util.concurrent.CompletionService<M3uCompleted> completion=
                new java.util.concurrent.ExecutorCompletionService<>(executor);
        ArrayList<java.util.concurrent.Future<M3uCompleted>> futures=new ArrayList<>();
        java.util.HashSet<String> completedIds=new java.util.HashSet<>();
        long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(7500L);
        int received=0,timedOut=0;
        try{
            for(VodSourceDefinitionParser.Source source:eligible){
                futures.add(completion.submit(()->{
                    try{return new M3uCompleted(source,m3uClient.search(source,query),null);}
                    catch(Exception error){return new M3uCompleted(source,
                            Collections.<VodM3uPlaylistClient.Item>emptyList(),error);}
                }));
            }
            while(received<eligible.size()&&!Thread.currentThread().isInterrupted()){
                long remaining=deadline-System.nanoTime();
                if(remaining<=0L)break;
                java.util.concurrent.Future<M3uCompleted> future=
                        completion.poll(remaining,java.util.concurrent.TimeUnit.NANOSECONDS);
                if(future==null)break;
                received++;
                try{
                    M3uCompleted done=future.get();
                    completedIds.add(done.source.id);
                    if(done.error!=null){
                        failures.add(new VodMultiSourceSearchCoordinator.SourceFailure(
                                done.source.id,done.source.name,done.error.getMessage()==null
                                ?"M3U 来源读取失败":done.error.getMessage()));
                        continue;
                    }
                    appendM3uMovies(movies,done.source,done.items);
                }catch(Exception error){
                    failures.add(new VodMultiSourceSearchCoordinator.SourceFailure(
                            "","M3U 来源","结果解析失败"));
                }
            }
        }catch(InterruptedException interrupted){
            Thread.currentThread().interrupt();
        }finally{
            for(int i=0;i<futures.size();i++){
                java.util.concurrent.Future<M3uCompleted> future=futures.get(i);
                if(completedIds.contains(eligible.get(i).id))continue;
                if(future.isDone()&&!future.isCancelled()){
                    try{
                        M3uCompleted done=future.get();
                        completedIds.add(done.source.id);
                        if(done.error==null)appendM3uMovies(movies,done.source,done.items);
                        else failures.add(new VodMultiSourceSearchCoordinator.SourceFailure(
                                done.source.id,done.source.name,"M3U 来源读取失败"));
                    }catch(Exception error){ }
                }else{
                    future.cancel(true);timedOut++;
                    failures.add(new VodMultiSourceSearchCoordinator.SourceFailure(
                            eligible.get(i).id,eligible.get(i).name,"M3U 来源超时或已取消"));
                }
            }
            executor.shutdownNow();
        }
        VodMultiSourceSearchCoordinator.SearchResult result=
                new VodMultiSourceSearchCoordinator.SearchResult(movies,failures,
                        completedIds.size(),timedOut);
        return new SearchAndPersistResult(result,catalogStore.persist(result,nowMillis));
    }

    private static void appendM3uMovies(
            List<VodMultiSourceSearchCoordinator.Movie> movies,
            VodSourceDefinitionParser.Source source,List<VodM3uPlaylistClient.Item> items){
        if(items==null)return;
        for(VodM3uPlaylistClient.Item item:items){
            if(movies.size()>=500)break;
            TvBoxCmsApiAdapter.Episode episode=
                    new TvBoxCmsApiAdapter.Episode(item.name,item.url);
            TvBoxCmsApiAdapter.PlayLine line=
                    new TvBoxCmsApiAdapter.PlayLine(source.name,
                            Collections.singletonList(episode));
            TvBoxCmsApiAdapter.VodItem vodItem=new TvBoxCmsApiAdapter.VodItem(
                    item.id,item.name,item.poster,"","","",item.category,"",
                    Collections.singletonList(line));
            VodMultiSourceSearchCoordinator.SourceResult sourceResult=
                    new VodMultiSourceSearchCoordinator.SourceResult(source,vodItem);
            movies.add(new VodMultiSourceSearchCoordinator.Movie(vodItem,
                    VodCatalogIdentityPolicy.MediaType.UNKNOWN,
                    Collections.singletonList(sourceResult)));
        }
    }

    private List<VodSourceDefinitionParser.Source> enabledCmsSources() {
        ArrayList<VodSourceDefinitionParser.Source> result=new ArrayList<>();
        for(VodSourceEntity row:sourceStore.getEnabled()) {
            if(!"TVBOX_API".equals(row.sourceKind)) continue;
            try { result.add(restore(row)); }
            catch(IllegalArgumentException invalid) { /* malformed local row is isolated */ }
        }
        return Collections.unmodifiableList(result);
    }

    private VodSourceDefinitionParser.Source requireEnabledCmsSource(String sourceId) {
        if(sourceId==null || sourceId.trim().isEmpty())
            throw new IllegalArgumentException("影视来源 ID 不能为空");
        for(VodSourceEntity row:sourceStore.getEnabled()) {
            if(sourceId.equals(row.sourceId)) {
                if(!"TVBOX_API".equals(row.sourceKind))
                    throw new IllegalArgumentException("该来源类型不支持 CMS 请求");
                return restore(row);
            }
        }
        throw new IllegalArgumentException("影视来源不存在或已停用");
    }

    private static VodSourceDefinitionParser.Source restore(VodSourceEntity row) {
        return VodSourceDefinitionParser.restorePersisted(row.sourceId,row.displayName,
                row.sourceKey,row.endpoint,row.sourceKind,row.searchable,row.quickSearch,
                row.filterable,row.categories,row.playUrl);
    }
}
