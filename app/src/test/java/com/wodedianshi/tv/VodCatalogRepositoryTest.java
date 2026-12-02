package com.wodedianshi.tv;

import static org.junit.Assert.*;
import android.content.Context;
import androidx.room.Room;
import com.wodedianshi.tv.db.AppDatabase;
import com.wodedianshi.tv.db.VodSourceStore;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class VodCatalogRepositoryTest {
    private AppDatabase database;
    private VodCatalogRepository repository;

    @Before public void setUp() {
        Context context=RuntimeEnvironment.getApplication();
        database=Room.inMemoryDatabaseBuilder(context,AppDatabase.class)
                .allowMainThreadQueries().build();
        VodSourceStore store=new VodSourceStore(database.vodSourceDao());
        TvBoxCmsSourceClient client=new TvBoxCmsSourceClient(url -> {
            if(url.contains("broken.example")) throw new java.io.IOException("offline");
            return "{\"list\":[{\"vod_id\":\"m-1\",\"vod_name\":\"测试电影\","
                    +"\"vod_year\":\"2024\",\"type_name\":\"动作片\","
                    +"\"vod_play_from\":\"线路A\","
                    +"\"vod_play_url\":\"正片$https://media.example/movie.m3u8\"}]}";
        });
        repository=new VodCatalogRepository(store,client,new VodSourceHealthTracker());
    }

    @After public void tearDown() { if(database!=null) database.close(); }

    @Test public void importedSourcesAreRestoredAndSearchedThroughCmsClient() {
        VodCatalogRepository.ImportReport report=repository.importTvBoxConfig(
                "{\"sites\":[{\"key\":\"alpha\",\"name\":\"站点A\","
                +"\"api\":\"https://a.example/api\"}]}",1000L);
        assertEquals(1,report.saved);
        VodMultiSourceSearchCoordinator.SearchResult result=
                repository.search("测试电影",1,20,2000L);
        assertEquals(1,result.searchedSources);
        assertEquals(1,result.movies.size());
        assertEquals("测试电影",result.movies.get(0).title);
        assertEquals(1,result.movies.get(0).sources.get(0).item.playLines.size());
    }

    @Test public void badSourceDoesNotBlockHealthySourceAndDisabledSourceIsExcluded() {
        VodCatalogRepository.ImportReport report=repository.importTvBoxConfig(
                "{\"sites\":[{\"key\":\"bad\",\"name\":\"坏源\","
                +"\"api\":\"https://broken.example/api\"},"
                +"{\"key\":\"good\",\"name\":\"好源\","
                +"\"api\":\"https://good.example/api\"}]}",1000L);
        assertEquals(2,report.saved);
        assertTrue(repository.getSources().stream().anyMatch(s->s.displayName.equals("好源")));
        VodMultiSourceSearchCoordinator.SearchResult result=
                repository.search("测试电影",1,20,2000L);
        assertEquals(1,result.movies.size());
        assertEquals(1,result.failures.size());
    }

    @Test public void disabledSourcesDoNotReceiveSearchRequests() {
        repository.importTvBoxConfig("{\"sites\":[{\"key\":\"alpha\","
                +"\"name\":\"站点A\",\"api\":\"https://a.example/api\"}]}",1000L);
        String id=repository.getSources().get(0).sourceId;
        assertTrue(repository.setSourceEnabled(id,false,2000L));
        VodMultiSourceSearchCoordinator.SearchResult result=
                repository.search("测试电影",1,20,2000L);
        assertEquals(0,result.searchedSources);
        assertTrue(result.movies.isEmpty());
    }
    @Test public void searchAndPersistStoresCanonicalWorkAndPlayableEpisodes() {
        repository.importTvBoxConfig("{\"sites\":[{\"key\":\"alpha\","
                +"\"name\":\"站点A\",\"api\":\"https://a.example/api\"}]}",1000L);
        com.wodedianshi.tv.db.VodCatalogStore catalogStore=
                new com.wodedianshi.tv.db.VodCatalogStore(database.vodCatalogDao());
        VodCatalogRepository.SearchAndPersistResult snapshot=
                repository.searchAndPersist("测试电影",1,20,2000L,catalogStore,3000L);
        assertEquals(1,snapshot.searchResult.movies.size());
        assertEquals(1,snapshot.persistedSourceItems);
        assertEquals(1,database.vodCatalogDao().countItems());
        assertEquals(1,database.vodCatalogDao().countLines());
        java.util.List<com.wodedianshi.tv.db.VodCatalogItemEntity> recent=catalogStore.recent(10);
        assertEquals("测试电影",recent.get(0).title);
        assertEquals(1,catalogStore.sources(recent.get(0).catalogId).size());
        java.util.List<com.wodedianshi.tv.db.VodPlaybackLineEntity> lines=
                catalogStore.lines(recent.get(0).catalogId);
        assertEquals(1,lines.size());
        assertEquals(1,catalogStore.episodes(lines.get(0).lineId).size());
        database.vodCatalogDao().saveSourceSnapshot(recent.get(0),
                catalogStore.sources(recent.get(0).catalogId).get(0),
                java.util.Collections.emptyList(),java.util.Collections.emptyList());
        assertEquals("Sparse refresh must not erase known playback lines",1,
                catalogStore.lines(recent.get(0).catalogId).size());
    }

    @Test public void sameSourceDistinctCmsIdsPersistAsIndependentDetailAndPlaybackRecords() {
        String config="{\\"sites\\":[{\\"key\\":\\"alpha\\","
                + "\\"name\\":\\"站点A\\",\\"api\\":\\"https://a.example/api\\"}]}";
        repository.importTvBoxConfig(config,1000L);
        VodSourceDefinitionParser.Result parsed=VodSourceDefinitionParser.parseTvBoxConfig(config);
        assertTrue(parsed.isUsable());
        TvBoxCmsApiAdapter.VodItem first=TvBoxCmsApiAdapter.parseResponse(
                "{\\"list\\":[{\\"vod_id\\":\\"vod-1\\",\\"vod_name\\":\\"同一部电影\\","
                + "\\"vod_year\\":\\"2024\\",\\"type_name\\":\\"动作片\\","
                + "\\"vod_play_from\\":\\"线路一\\","
                + "\\"vod_play_url\\":\\"正片$https://media.example/one.m3u8\\"}]}").get(0);
        TvBoxCmsApiAdapter.VodItem second=TvBoxCmsApiAdapter.parseResponse(
                "{\\"list\\":[{\\"vod_id\\":\\"vod-2\\",\\"vod_name\\":\\"同一部电影\\","
                + "\\"vod_year\\":\\"2024\\",\\"type_name\\":\\"动作片\\","
                + "\\"vod_play_from\\":\\"线路二\\","
                + "\\"vod_play_url\\":\\"正片$https://media.example/two.m3u8\\"}]}").get(0);
        VodMultiSourceSearchCoordinator.SearchResult result=
                VodMultiSourceSearchCoordinator.search(parsed.sources,"同一部电影",1,20,2000L,
                        (source,keyword,page,pageSize)->java.util.Arrays.asList(first,second));
        assertEquals(1,result.movies.size());
        assertEquals(2,result.movies.get(0).sources.size());

        com.wodedianshi.tv.db.VodCatalogStore catalog=
                new com.wodedianshi.tv.db.VodCatalogStore(database.vodCatalogDao());
        assertEquals(2,catalog.persist(result,3000L));
        com.wodedianshi.tv.db.VodCatalogItemEntity canonical=catalog.recent(10).get(0);
        java.util.List<com.wodedianshi.tv.db.VodCatalogSourceItemEntity> sourceItems=
                catalog.sources(canonical.catalogId);
        assertEquals(2,sourceItems.size());
        assertTrue(sourceItems.stream().anyMatch(row->row.sourceItemId.equals("vod-1")));
        assertTrue(sourceItems.stream().anyMatch(row->row.sourceItemId.equals("vod-2")));
        assertEquals(1,catalog.linesForSourceItem(canonical.catalogId,
                parsed.sources.get(0).id,"vod-1").size());
        assertEquals(1,catalog.linesForSourceItem(canonical.catalogId,
                parsed.sources.get(0).id,"vod-2").size());
    }

    @Test public void mismatchedDetailIdCannotReplaceExistingPlaybackRoutes() {
        repository.importTvBoxConfig("{\"sites\":[{\"key\":\"alpha\","
                +"\"name\":\"站点A\",\"api\":\"https://a.example/api\"}]}",1000L);
        com.wodedianshi.tv.db.VodCatalogStore catalog=
                new com.wodedianshi.tv.db.VodCatalogStore(database.vodCatalogDao());
        repository.searchAndPersist("测试电影",1,20,2000L,catalog,3000L);
        com.wodedianshi.tv.db.VodCatalogItemEntity item=catalog.recent(10).get(0);
        com.wodedianshi.tv.db.VodPlaybackLineEntity originalLine=catalog.lines(item.catalogId).get(0);
        String originalUrl=catalog.episodes(originalLine.lineId).get(0).playbackUrl;
        TvBoxCmsApiAdapter.VodItem unrelated=TvBoxCmsApiAdapter.parseResponse(
                "{\"list\":[{\"vod_id\":\"other-id\",\"vod_name\":\"其他影片\","
                +"\"vod_play_from\":\"新线路\",\"vod_play_url\":\"正片$https://media.example/other.m3u8\"}]}").get(0);
        int persisted=catalog.persistDetail(item.catalogId,originalLine.sourceId,
                originalLine.sourceItemId,unrelated,4000L);
        assertEquals(0,persisted);
        assertEquals(1,catalog.lines(item.catalogId).size());
        assertEquals(originalUrl,catalog.episodes(originalLine.lineId).get(0).playbackUrl);
    }

    @Test public void persistedSourceCooldownIsRestoredByNewRepositoryInstance() {
        VodSourceStore store=new VodSourceStore(database.vodSourceDao());
        java.util.concurrent.atomic.AtomicInteger requests=new java.util.concurrent.atomic.AtomicInteger();
        VodSourceHealthTracker firstTracker=new VodSourceHealthTracker(1,60000L,60000L,
                System::currentTimeMillis);
        TvBoxCmsSourceClient failingClient=new TvBoxCmsSourceClient(url -> {
            requests.incrementAndGet();
            throw new java.io.IOException("offline");
        });
        VodCatalogRepository first=new VodCatalogRepository(store,failingClient,firstTracker);
        first.importTvBoxConfig("{\"sites\":[{\"key\":\"cooldown\","
                +"\"name\":\"冷却源\",\"api\":\"https://cooldown.example/api\"}]}",
                System.currentTimeMillis());
        VodMultiSourceSearchCoordinator.SearchResult failed=
                first.search("测试电影",1,20,2000L);
        assertEquals(1,failed.failures.size());
        assertEquals(1,requests.get());

        VodSourceHealthTracker restoredTracker=new VodSourceHealthTracker(1,60000L,60000L,
                System::currentTimeMillis);
        TvBoxCmsSourceClient shouldNotRun=new TvBoxCmsSourceClient(url -> {
            requests.incrementAndGet();
            throw new AssertionError("cooldown source must not be queried after restart");
        });
        VodCatalogRepository restored=new VodCatalogRepository(store,shouldNotRun,restoredTracker);
        VodMultiSourceSearchCoordinator.SearchResult skipped=
                restored.search("测试电影",1,20,2000L);
        assertEquals(1,skipped.failures.size());
        assertTrue(skipped.failures.get(0).reason.contains("冷却"));
        assertEquals(1,requests.get());
    }

}
