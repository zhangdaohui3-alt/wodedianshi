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

    public VodCatalogRepository(VodSourceStore sourceStore,TvBoxCmsSourceClient client,
            VodSourceHealthTracker healthTracker) {
        if(sourceStore==null || client==null) throw new IllegalArgumentException("source store and client are required");
        this.sourceStore=sourceStore; this.client=client; this.healthTracker=healthTracker;
    }

    public ImportReport importTvBoxConfig(String rawConfig,long nowMillis) {
        VodSourceDefinitionParser.Result parsed=VodSourceDefinitionParser.parseTvBoxConfig(rawConfig);
        if(!parsed.isUsable()) return new ImportReport(0,parsed.rejectedCount,parsed.error);
        int saved=sourceStore.importParsed(parsed,nowMillis);
        return new ImportReport(saved,parsed.rejectedCount+(parsed.sources.size()-saved),
                saved==0?"没有来源成功保存":"");
    }

    public VodMultiSourceSearchCoordinator.SearchResult search(
            String keyword,int page,int pageSize,long timeoutMs) {
        List<VodSourceDefinitionParser.Source> sources=enabledCmsSources();
        return VodMultiSourceSearchCoordinator.search(sources,keyword,page,pageSize,timeoutMs,
                client::search,healthTracker);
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
        return sourceStore.setEnabled(sourceId,enabled,nowMillis);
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
