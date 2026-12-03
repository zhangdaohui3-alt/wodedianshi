package com.wodedianshi.tv.epg;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import com.wodedianshi.tv.SourceUpdateActivityPolicy;
import com.wodedianshi.tv.db.AppDatabase;
import com.wodedianshi.tv.db.ChannelListRow;
import com.wodedianshi.tv.db.EpgProgrammeStore;
import com.wodedianshi.tv.db.EpgSourceStore;
import com.wodedianshi.tv.db.RoomDatabaseProvider;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Single WorkManager entry point for configured XMLTV feeds.
 *
 * EPG refresh is deliberately lower priority than playback. The worker yields
 * before opening a feed when playback is active and cooperatively cancels its
 * input streams if a live/VOD session starts while importing.
 */
public final class EpgSourceRefreshWorker extends Worker {
    private static final String UNIQUE_WORK = "mytv_epg_source_refresh";
    private static final String PERIODIC_WORK = "mytv_epg_source_refresh_periodic";
    private static final int CHANNEL_PAGE_SIZE = 500;

    public EpgSourceRefreshWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    public static void enqueue(@NonNull Context context) {
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build();
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(EpgSourceRefreshWorker.class)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15L, TimeUnit.MINUTES)
                .addTag(UNIQUE_WORK)
                .build();
        WorkManager manager = WorkManager.getInstance(context.getApplicationContext());
        manager.enqueueUniqueWork(UNIQUE_WORK, ExistingWorkPolicy.KEEP, request);
        PeriodicWorkRequest periodic = new PeriodicWorkRequest.Builder(
                EpgSourceRefreshWorker.class, 15L, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .setInputData(new Data.Builder().putBoolean("epg_due_only", true).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15L, TimeUnit.MINUTES)
                .addTag(PERIODIC_WORK)
                .build();
        manager.enqueueUniquePeriodicWork(
                PERIODIC_WORK, ExistingPeriodicWorkPolicy.KEEP, periodic);
    }

    @NonNull @Override public Result doWork() {
        if (isStopped()) return Result.success();
        if (SourceUpdateActivityPolicy.isPlaybackActive()) return Result.retry();
        try {
            AppDatabase database = RoomDatabaseProvider.get(getApplicationContext());
            EpgSourceStore sourceStore = new EpgSourceStore(database.epgSourceDao());
            if (sourceStore.getEnabled().isEmpty()) return Result.success();

            EpgProgrammeStore programmeStore = new EpgProgrammeStore(database.epgProgrammeDao());
            EpgXmlTvImportService importer = new EpgXmlTvImportService(
                    new XmlTvIngestionParser(), programmeStore);
            EpgSourceRefreshCoordinator coordinator = new EpgSourceRefreshCoordinator(
                    getApplicationContext(), sourceStore, importer,
                    new EpgSourceRefreshCoordinator.ChannelCatalog() {
                        @Override public List<EpgChannelMappingPolicy.ChannelDefinition> loadDefinitions() {
                            List<EpgChannelMappingPolicy.ChannelDefinition> definitions =
                                    new ArrayList<EpgChannelMappingPolicy.ChannelDefinition>();
                            int offset = 0;
                            while (!isStopped()) {
                                List<ChannelListRow> page = database.channelDao()
                                        .getAllChannelListPage(CHANNEL_PAGE_SIZE, offset);
                                if (page == null || page.isEmpty()) break;
                                for (ChannelListRow row : page) {
                                    if (row == null || row.id == null || row.id.trim().isEmpty()) continue;
                                    List<String> ids = row.tvgId == null || row.tvgId.trim().isEmpty()
                                            ? Collections.<String>emptyList()
                                            : Collections.singletonList(row.tvgId);
                                    List<String> aliases = Arrays.asList(
                                            row.name == null ? "" : row.name,
                                            row.tvgName == null ? "" : row.tvgName);
                                    definitions.add(new EpgChannelMappingPolicy.ChannelDefinition(
                                            row.id, ids, aliases));
                                }
                                if (page.size() < CHANNEL_PAGE_SIZE) break;
                                offset += page.size();
                            }
                            return definitions;
                        }

                        @Override public Map<String, String> loadManualOverrides(String sourceId) {
                            return Collections.emptyMap();
                        }
                    });
            List<EpgSourceRefreshCoordinator.SourceResult> results = coordinator
                    .refreshEnabledSources(() -> isStopped()
                            || SourceUpdateActivityPolicy.isPlaybackActive()
                            || Thread.currentThread().isInterrupted(),
                            getInputData().getBoolean("epg_due_only", false));
            for (EpgSourceRefreshCoordinator.SourceResult result : results) {
                if (!result.success && "已取消".equals(result.error)) return Result.retry();
            }
            return isStopped() || SourceUpdateActivityPolicy.isPlaybackActive()
                    ? Result.retry() : Result.success();
        } catch (RuntimeException failure) {
            android.util.Log.e("MyTVEPG", "EPG refresh worker failed", failure);
            return Result.retry();
        }
    }
}
