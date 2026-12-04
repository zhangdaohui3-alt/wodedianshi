package com.wodedianshi.tv.epg;

import android.content.Context;
import com.wodedianshi.tv.db.EpgSourceEntity;
import com.wodedianshi.tv.db.EpgSourceStore;
import com.wodedianshi.tv.resilience.RecoveryCoordinator;
import com.wodedianshi.tv.resilience.RecoveryPolicy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/**
 * Refreshes enabled EPG sources independently in configured priority order.
 * A bad feed never prevents the remaining sources from refreshing. Transient
 * transport failures receive bounded, verified retries per source.
 */
public final class EpgSourceRefreshCoordinator {
    private static final RecoveryPolicy SOURCE_RECOVERY_POLICY =
            new RecoveryPolicy(3, 750L, 4_000L, 2.0d, 3, 60_000L);

    public interface ChannelCatalog {
        List<EpgChannelMappingPolicy.ChannelDefinition> loadDefinitions();
        Map<String, String> loadManualOverrides(String sourceId);
    }

    public static final class SourceResult {
        public final String sourceId;
        public final boolean success;
        public final int importedProgrammes;
        public final int unmappedProgrammes;
        public final String error;

        private SourceResult(String id, boolean ok, int imported, int unmapped, String message) {
            sourceId = id;
            success = ok;
            importedProgrammes = imported;
            unmappedProgrammes = unmapped;
            error = message;
        }
    }

    private final Context context;
    private final EpgSourceStore sourceStore;
    private final EpgXmlTvImportService importService;
    private final ChannelCatalog channelCatalog;
    private final RecoveryCoordinator recoveryCoordinator;

    public EpgSourceRefreshCoordinator(Context context, EpgSourceStore sourceStore,
            EpgXmlTvImportService importService, ChannelCatalog channelCatalog) {
        if (context == null || sourceStore == null || importService == null || channelCatalog == null)
            throw new IllegalArgumentException("refresh dependencies are required");
        this.context = context.getApplicationContext();
        this.sourceStore = sourceStore;
        this.importService = importService;
        this.channelCatalog = channelCatalog;
        this.recoveryCoordinator = new RecoveryCoordinator();
    }

    public List<SourceResult> refreshEnabledSources(BooleanSupplier cancelled) {
        return refreshEnabledSources(cancelled, false);
    }

    /** Periodic work honors each feed's interval; explicit one-time refresh can force all feeds. */
    public List<SourceResult> refreshEnabledSources(BooleanSupplier cancelled, boolean dueOnly) {
        BooleanSupplier stop = cancelled == null ? () -> false : cancelled;
        List<EpgSourceEntity> sources = dueOnly
                ? sourceStore.getDueEnabled(System.currentTimeMillis())
                : sourceStore.getEnabled();
        List<SourceResult> results = new ArrayList<SourceResult>();
        List<EpgChannelMappingPolicy.ChannelDefinition> definitions =
                channelCatalog.loadDefinitions();
        if (definitions == null) definitions = Collections.emptyList();

        for (EpgSourceEntity source : sources) {
            if (stop.getAsBoolean() || Thread.currentThread().isInterrupted()) break;
            long attemptAt = System.currentTimeMillis();
            final List<EpgChannelMappingPolicy.ChannelDefinition> safeDefinitions = definitions;
            RecoveryCoordinator.Result<EpgXmlTvImportService.ImportReport> recovered =
                    recoveryCoordinator.recover("epg-source:" + source.sourceId,
                            SOURCE_RECOVERY_POLICY,
                            () -> {
                                if (stop.getAsBoolean() || Thread.currentThread().isInterrupted()) {
                                    throw new CancellationException("EPG refresh cancelled");
                                }
                                try {
                                    EpgXmlTvImportService.ImportReport report = importService.importFeed(
                                            new EpgSourceInputFactory(context, source, stop),
                                            safeDefinitions,
                                            channelCatalog.loadManualOverrides(source.sourceId),
                                            System.currentTimeMillis());
                                    if (stop.getAsBoolean() || Thread.currentThread().isInterrupted()) {
                                        throw new CancellationException("EPG refresh cancelled");
                                    }
                                    return report;
                                } catch (java.io.IOException failure) {
                                    if (stop.getAsBoolean() || Thread.currentThread().isInterrupted()) {
                                        throw new CancellationException("EPG refresh cancelled");
                                    }
                                    throw failure;
                                }
                            },
                            report -> report != null);

            if (recovered.recovered()) {
                long completedAt = System.currentTimeMillis();
                EpgXmlTvImportService.ImportReport report = recovered.value;
                sourceStore.recordRefresh(source.sourceId, attemptAt, completedAt, "", completedAt);
                results.add(new SourceResult(source.sourceId, true,
                        report.importedProgrammeCount, report.unmappedProgrammeCount, ""));
                continue;
            }

            boolean wasCancelled = recovered.status == RecoveryCoordinator.Status.CANCELLED
                    || stop.getAsBoolean() || Thread.currentThread().isInterrupted();
            String safeMessage = wasCancelled ? "已取消"
                    : "导入失败（" + recovered.status.name() + "）";
            long completedAt = System.currentTimeMillis();
            sourceStore.recordRefresh(source.sourceId, attemptAt, 0L, safeMessage, completedAt);
            results.add(new SourceResult(source.sourceId, false, 0, 0, safeMessage));
            if (wasCancelled) break;
        }
        return Collections.unmodifiableList(results);
    }
}
