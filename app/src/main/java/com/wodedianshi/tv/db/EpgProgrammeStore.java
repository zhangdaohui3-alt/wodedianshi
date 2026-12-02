package com.wodedianshi.tv.db;

import com.wodedianshi.tv.EpgProgrammePolicy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Durable EPG boundary. Normalization is shared with replay eligibility, while
 * persistence keeps provider IDs and configured-source ownership independently keyed.
 */
public final class EpgProgrammeStore {
    private final EpgProgrammeDao dao;

    public EpgProgrammeStore(EpgProgrammeDao dao) {
        if (dao == null) throw new IllegalArgumentException("dao is required");
        this.dao = dao;
    }

    /** Additive compatibility path for legacy/unattributed programme imports. */
    public int save(List<EpgProgrammePolicy.Programme> incoming, long updatedAtMillis) {
        if (updatedAtMillis <= 0L) return 0;
        List<EpgProgrammePolicy.Programme> normalized =
                EpgProgrammePolicy.normalizeAndMerge(incoming);
        if (normalized.isEmpty()) return 0;

        List<EpgProgrammeEntity> programmes = new ArrayList<EpgProgrammeEntity>(normalized.size());
        List<EpgProviderProgrammeIdEntity> providerIds = new ArrayList<EpgProviderProgrammeIdEntity>();
        for (EpgProgrammePolicy.Programme programme : normalized) {
            String titleKey = titleKey(programme.title);
            if (titleKey.isEmpty()) continue;
            programmes.add(new EpgProgrammeEntity(
                    programme.channelId, programme.startMillis, titleKey,
                    programme.title, programme.description, programme.endMillis, updatedAtMillis, true));
            appendProviderIds(providerIds, programme, titleKey);
        }
        if (programmes.isEmpty()) return 0;
        dao.upsertBatch(programmes, providerIds);
        return programmes.size();
    }

    /**
     * Atomically replace one configured source's complete contribution set.
     * Call only after both XMLTV passes have completed successfully.
     */
    public int replaceSource(String sourceId, List<EpgProgrammePolicy.Programme> incoming,
            long updatedAtMillis) {
        String owner = clean(sourceId);
        if (owner.isEmpty() || updatedAtMillis <= 0L) return 0;
        List<EpgProgrammePolicy.Programme> normalized =
                EpgProgrammePolicy.normalizeAndMerge(incoming);
        // An empty list is meaningful: a successfully parsed complete feed with no
        // programmes withdraws this source's previous contribution set atomically.
        List<EpgProgrammeEntity> programmes = new ArrayList<EpgProgrammeEntity>(normalized.size());
        List<EpgProgrammeSourceEntity> contributions =
                new ArrayList<EpgProgrammeSourceEntity>(normalized.size());
        List<EpgProviderProgrammeIdEntity> providerIds =
                new ArrayList<EpgProviderProgrammeIdEntity>();
        List<EpgProviderProgrammeIdSourceEntity> providerIdContributions =
                new ArrayList<EpgProviderProgrammeIdSourceEntity>();
        for (EpgProgrammePolicy.Programme programme : normalized) {
            String channelId = clean(programme.channelId);
            String titleKey = titleKey(programme.title);
            if (channelId.isEmpty() || titleKey.isEmpty()) continue;
            programmes.add(new EpgProgrammeEntity(
                    channelId, programme.startMillis, titleKey,
                    programme.title, programme.description, programme.endMillis,
                    updatedAtMillis, false));
            contributions.add(new EpgProgrammeSourceEntity(
                    owner, channelId, programme.startMillis, titleKey));
            for (Map.Entry<String, String> entry : programme.providerProgrammeIds.entrySet()) {
                String providerId = clean(entry.getKey());
                String programmeId = clean(programme.providerProgrammeIdFor(providerId));
                if (providerId.isEmpty() || programmeId.isEmpty()) continue;
                providerIds.add(new EpgProviderProgrammeIdEntity(
                        providerId, channelId, programme.startMillis,
                        titleKey, programmeId, false));
                providerIdContributions.add(new EpgProviderProgrammeIdSourceEntity(
                        owner, providerId, channelId, programme.startMillis, titleKey, programmeId));
            }
        }
        dao.replaceSourceBatch(owner, programmes, contributions,
                providerIds, providerIdContributions);
        return programmes.size();
    }

    private static void appendProviderIds(List<EpgProviderProgrammeIdEntity> target,
            EpgProgrammePolicy.Programme programme, String titleKey) {
        for (Map.Entry<String, String> entry : programme.providerProgrammeIds.entrySet()) {
            String providerId = clean(entry.getKey());
            String programmeId = clean(programme.providerProgrammeIdFor(providerId));
            if (!providerId.isEmpty() && !programmeId.isEmpty()) {
                target.add(new EpgProviderProgrammeIdEntity(
                        providerId, programme.channelId, programme.startMillis,
                        titleKey, programmeId));
            }
        }
    }

    public List<EpgProgrammeEntity> getWindow(String channelId, long fromMillis, long untilMillis) {
        if (clean(channelId).isEmpty() || fromMillis <= 0L || untilMillis <= fromMillis) {
            return Collections.emptyList();
        }
        List<EpgProgrammeEntity> rows = dao.getProgrammeWindow(channelId, fromMillis, untilMillis);
        return rows == null ? Collections.<EpgProgrammeEntity>emptyList()
                : Collections.unmodifiableList(new ArrayList<EpgProgrammeEntity>(rows));
    }

    public String getProviderProgrammeId(EpgProgrammeEntity programme, String providerId) {
        if (programme == null || clean(providerId).isEmpty()) return "";
        String sourceOwnedId = dao.getPreferredSourceProviderProgrammeId(
                providerId, programme.channelId, programme.startMillis, programme.titleKey);
        if (!clean(sourceOwnedId).isEmpty()) return clean(sourceOwnedId);
        EpgProviderProgrammeIdEntity legacy = dao.getProviderProgrammeId(
                providerId, programme.channelId, programme.startMillis, programme.titleKey);
        return legacy == null ? "" : clean(legacy.programmeId);
    }

    public int pruneExpired(long cutoffMillis) {
        return cutoffMillis <= 0L ? 0 : dao.deleteExpiredBefore(cutoffMillis);
    }

    static String titleKey(String title) {
        return clean(title).toLowerCase(Locale.ROOT);
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
