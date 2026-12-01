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
        repository.importTvBoxConfig("{\\"sites\\":[{\\"key\\":\\"alpha\\","
                +"\\"name\\":\\"站点A\\",\\"api\\":\\"https://a.example/api\\"}]}",1000L);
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

}
