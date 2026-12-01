package com.wodedianshi.tv;

import android.content.Context;
import android.util.Log;
import com.wodedianshi.tv.db.AppDatabase;
import com.wodedianshi.tv.db.RoomDatabaseProvider;
import com.wodedianshi.tv.db.VodSourceEntity;
import com.wodedianshi.tv.db.VodSourceStore;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Persists verified VOD playback outcomes without performing Room I/O on the
 * player/UI callback thread. A Media3 first frame is a playback success;
 * a failure is recorded only after the LibVLC fallback also fails or times out.
 */
public final class VodPlaybackHealthReporter {
    private static final String TAG="MyTVVodHealth";
    private static final ExecutorService IO=Executors.newSingleThreadExecutor(runnable -> {
        Thread thread=new Thread(runnable,"mytv-vod-health");
        thread.setDaemon(true);
        return thread;
    });

    private VodPlaybackHealthReporter() {}

    private static final int OUTCOME_STARTUP=0;
    private static final int OUTCOME_PLAYBACK_SUCCESS=1;
    private static final int OUTCOME_FAILURE=2;

    public static void reportPlaybackStartup(Context context,String sourceId) {
        submit(context,sourceId,OUTCOME_STARTUP);
    }

    public static void reportPlaybackSuccess(Context context,String sourceId) {
        submit(context,sourceId,OUTCOME_PLAYBACK_SUCCESS);
    }

    public static void reportPlaybackFailure(Context context,String sourceId) {
        submit(context,sourceId,OUTCOME_FAILURE);
    }

    private static void submit(Context context,String sourceId,int outcome) {
        if(context==null || sourceId==null || sourceId.trim().isEmpty()) return;
        final Context app=context.getApplicationContext();
        final String id=sourceId.trim();
        try {
            IO.execute(() -> persist(app,id,outcome));
        } catch(RuntimeException rejected) {
            Log.w(TAG,"Playback health update was not queued: "+rejected.getClass().getSimpleName());
        }
    }

    private static void persist(Context context,String sourceId,int outcome) {
        try {
            AppDatabase database=RoomDatabaseProvider.get(context);
            VodSourceStore store=new VodSourceStore(database.vodSourceDao());
            VodSourceHealthTracker tracker=new VodSourceHealthTracker();
            for(VodSourceEntity row:store.getAll()) {
                tracker.restorePersisted(row.sourceId,row.consecutiveFailures,
                        row.lastSuccessAtMillis,
                        row.consecutiveFailures>0?row.lastAttemptAtMillis:0L,
                        row.cooldownUntilMillis,
                        row.consecutiveFailures>0?row.lastError:"");
            }
            if(outcome==OUTCOME_PLAYBACK_SUCCESS) tracker.recordPlaybackSuccess(sourceId,0L);
            else if(outcome==OUTCOME_STARTUP) tracker.recordProbeSuccess(sourceId,0L);
            else tracker.recordFailure(sourceId,VodSourceHealthTracker.FailureKind.PLAYBACK);
            VodSourceHealthTracker.Snapshot snapshot=tracker.snapshot(sourceId);
            long now=System.currentTimeMillis();
            long attemptedAt=Math.max(snapshot.lastFailureAtMillis,snapshot.lastSuccessAtMillis);
            if(attemptedAt<=0L) attemptedAt=now;
            store.recordHealth(sourceId,attemptedAt,snapshot.lastSuccessAtMillis,
                    snapshot.consecutiveFailures,snapshot.cooldownUntilMillis,
                    snapshot.lastFailure,now);
        } catch(Exception failure) {
            // Playback must never be interrupted by a diagnostic/health persistence issue.
            Log.w(TAG,"Could not persist playback health: "+failure.getClass().getSimpleName());
        }
    }
}
