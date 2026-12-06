package com.wodedianshi.tv.db;

import static org.junit.Assert.*;
import android.content.Context;
import androidx.room.Room;
import com.wodedianshi.tv.VodSourceDefinitionParser;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class VodSourceStoreTest {
    private AppDatabase database;
    private VodSourceStore store;

    @Before public void setUp() {
        Context context=RuntimeEnvironment.getApplication();
        database=Room.inMemoryDatabaseBuilder(context,AppDatabase.class)
                .allowMainThreadQueries().build();
        store=new VodSourceStore(database.vodSourceDao());
    }

    @After public void tearDown() { if(database!=null) database.close(); }

    @Test public void importsAndUpdatesSourceWithoutErasingHealthOrCreationTime() {
        VodSourceDefinitionParser.Result parsed=VodSourceDefinitionParser.parseTvBoxConfig(
                "{\"sites\":[{\"key\":\"alpha\",\"name\":\"站点A\","
                +"\"api\":\"https://a.example/api\",\"type\":\"1\"}]}");
        assertEquals(1,store.importParsed(parsed,1000L));
        VodSourceEntity first=store.getAll().get(0);
        assertEquals(1000L,first.createdAtMillis);
        assertTrue(store.recordHealth(first.sourceId,1100L,1000L,2,5000L,"TIMEOUT",1200L));

        VodSourceDefinitionParser.Result renamed=VodSourceDefinitionParser.parseTvBoxConfig(
                "{\"sites\":[{\"key\":\"alpha\",\"name\":\"站点A新版\","
                +"\"api\":\"https://a.example/api\",\"type\":\"1\"}]}");
        assertEquals(1,store.importParsed(renamed,2000L));
        VodSourceEntity updated=store.getAll().get(0);
        assertEquals(first.sourceId,updated.sourceId);
        assertEquals(1000L,updated.createdAtMillis);
        assertEquals(2,updated.consecutiveFailures);
        assertEquals(1000L,updated.lastSuccessAtMillis);
        assertEquals(5000L,updated.cooldownUntilMillis);
        assertEquals("站点A新版",updated.displayName);
    }

    @Test public void changedEndpointCreatesIndependentCleanSourceIdentity() {
        VodSourceDefinitionParser.Result first=VodSourceDefinitionParser.parseTvBoxConfig(
                "{\"sites\":[{\"key\":\"alpha\",\"name\":\"站点A\","
                +"\"api\":\"https://a.example/api\"}]}");
        store.importParsed(first,1000L);
        VodSourceEntity original=store.getAll().get(0);
        assertTrue(store.recordHealth(original.sourceId,1500L,1200L,3,9000L,"TIMEOUT",1600L));
        VodSourceDefinitionParser.Result changed=VodSourceDefinitionParser.parseTvBoxConfig(
                "{\"sites\":[{\"key\":\"alpha\",\"name\":\"站点A\","
                +"\"api\":\"https://b.example/api\"}]}");
        assertEquals(1,store.importParsed(changed,2000L));
        assertEquals(2,store.getAll().size());
        VodSourceEntity originalAfter=database.vodSourceDao().getById(original.sourceId);
        assertEquals(3,originalAfter.consecutiveFailures);
        VodSourceEntity added=null;
        for(VodSourceEntity row:store.getAll())if(row.endpoint.equals("https://b.example/api"))added=row;
        assertNotNull(added);
        assertEquals(0,added.consecutiveFailures);
        assertEquals(0L,added.cooldownUntilMillis);
        assertEquals("",added.lastError);
    }

    @Test public void explicitReEnableClearsStaleCircuitBreakerState() {
        VodSourceDefinitionParser.Result parsed=VodSourceDefinitionParser.parseTvBoxConfig(
                "{\"sites\":[{\"key\":\"alpha\",\"name\":\"站点A\","
                +"\"api\":\"https://a.example/api\"}]}");
        store.importParsed(parsed,1000L);
        String id=store.getAll().get(0).sourceId;
        assertTrue(store.recordHealth(id,1500L,1000L,3,9000L,"INVALID_CONFIG",1600L));
        assertTrue(store.setEnabled(id,true,2000L));
        VodSourceEntity restored=store.getAll().get(0);
        assertTrue(restored.enabled);
        assertEquals(0,restored.consecutiveFailures);
        assertEquals(0L,restored.cooldownUntilMillis);
        assertEquals(0L,restored.lastAttemptAtMillis);
        assertEquals("",restored.lastError);
        assertEquals(1000L,restored.lastSuccessAtMillis);
    }

    @Test public void enableDisableAndDeleteArePersisted() {
        VodSourceDefinitionParser.Result parsed=VodSourceDefinitionParser.parseTvBoxConfig(
                "{\"sites\":[{\"key\":\"alpha\",\"name\":\"站点A\","
                +"\"api\":\"https://a.example/api\"}]}");
        store.importParsed(parsed,1000L);
        String id=store.getAll().get(0).sourceId;
        assertTrue(store.setEnabled(id,false,2000L));
        assertTrue(store.getEnabled().isEmpty());
        assertTrue(store.delete(id));
        assertEquals(0,database.vodSourceDao().count());
    }

    @Test public void rejectsCredentialsAndUnsafeSchemesAtPersistenceBoundary() {
        assertInvalid("https://user:pass@example.com/api");
        assertInvalid("file:///data/private.json");
        assertInvalid("javascript:alert(1)");
    }

    private static void assertInvalid(String endpoint) {
        boolean rejected=false;
        try { VodSourceStore.validate("测试源",endpoint,1000L); }
        catch(IllegalArgumentException expected) { rejected=true; }
        assertTrue(rejected);
    }
}
