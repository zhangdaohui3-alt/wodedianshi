package com.wodedianshi.tv.db;

/**
 * Flat Room projection for one canonical EPG programme and one optional
 * provider-specific catch-up identity. A programme can therefore appear in
 * multiple rows when several providers publish independent replay IDs.
 */
public final class EpgProgrammeProviderProjection {
    public String channelId;
    public long startMillis;
    public String titleKey;
    public String title;
    public String description;
    public long endMillis;
    public long updatedAtMillis;
    /** Null when the LEFT JOIN found no replay identity for this programme. */
    public String providerId;
    public String providerProgrammeId;
}
