package com.wodedianshi.tv.db;

import com.wodedianshi.tv.EpgProgrammePolicy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Durable EPG boundary. Normalization is shared with replay eligibility, while
 * persistence keeps provider IDs in a separate keyed table.
 */
public final class EpgProgrammeStore {
    private final EpgProgrammeDao dao;

    public EpgProgrammeStore(EpgProgrammeDao dao) {
        if (dao == null) throw new IllegalArgumentException("dao is required");
        this.dao = dao;
    }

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
                    programme.title, programme.description, programme.endMillis, updatedAtMillis));
            for (Map.Entry<String, String> entry : programme.providerProgrammeIds.entrySet()) {
                String providerId = clean(entry.getKey());
                String programmeId = clean(programme.providerProgrammeIdFor(providerId));
                if (!providerId.isEmpty() && !programmeId.isEmpty()) {
                    providerIds.add(new EpgProviderProgrammeIdEntity(
                            providerId, programme.channelId, programme.startMillis,
                            titleKey, programmeId));
                }
            }
        }
        if (programmes.isEmpty()) return 0;
        dao.upsertBatch(programmes, providerIds);
        return programmes.size();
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
        EpgProviderProgrammeIdEntity row = dao.getProviderProgrammeId(
                providerId, programme.channelId, programme.startMillis, programme.titleKey);
        return row == null ? "" : clean(row.programmeId);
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
