package com.wodedianshi.tv.epg;

import android.content.Context;
import com.wodedianshi.tv.db.EpgSourceEntity;
import com.wodedianshi.tv.db.EpgSourceStore;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.xml.sax.SAXException;

/**
 * Refreshes enabled EPG sources independently in configured priority order.
 * A bad feed never prevents the remaining sources from refreshing.
 */
public final class EpgSourceRefreshCoordinator {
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

    public EpgSourceRefreshCoordinator(Context context, EpgSourceStore sourceStore,
            EpgXmlTvImportService importService, ChannelCatalog channelCatalog) {
        if (context == null || sourceStore == null || importService == null || channelCatalog == null)
            throw new IllegalArgumentException("refresh dependencies are required");
        this.context = context.getApplicationContext();
        this.sourceStore = sourceStore;
        this.importService = importService;
        this.channelCatalog = channelCatalog;
    }

    public List<SourceResult> refreshEnabledSources(BooleanSupplier cancelled) {
        BooleanSupplier stop = cancelled == null ? () -> false : cancelled;
        List<EpgSourceEntity> sources = sourceStore.getEnabled();
        List<SourceResult> results = new ArrayList<SourceResult>();
        List<EpgChannelMappingPolicy.ChannelDefinition> definitions =
                channelCatalog.loadDefinitions();
        if (definitions == null) definitions = Collections.emptyList();

        for (EpgSourceEntity source : sources) {
            if (stop.getAsBoolean() || Thread.currentThread().isInterrupted()) break;
            long attemptAt = System.currentTimeMillis();
            try {
                EpgXmlTvImportService.ImportReport report = importService.importFeed(
                        new EpgSourceInputFactory(context, source, stop),
                        definitions, channelCatalog.loadManualOverrides(source.sourceId),
                        System.currentTimeMillis());
                long completedAt = System.currentTimeMillis();
                sourceStore.recordRefresh(source.sourceId, attemptAt, completedAt, "", completedAt);
                results.add(new SourceResult(source.sourceId, true,
                        report.importedProgrammeCount, report.unmappedProgrammeCount, ""));
            } catch (IOException | SAXException | RuntimeException error) {
                boolean wasCancelled = stop.getAsBoolean() || Thread.currentThread().isInterrupted();
                String safeMessage = wasCancelled ? "已取消"
                        : "导入失败（" + error.getClass().getSimpleName() + "）";
                long completedAt = System.currentTimeMillis();
                sourceStore.recordRefresh(source.sourceId, attemptAt, 0L,
                        safeMessage, completedAt);
                results.add(new SourceResult(source.sourceId, false, 0, 0, safeMessage));
                if (wasCancelled) break;
            }
        }
        return Collections.unmodifiableList(results);
    }
}
