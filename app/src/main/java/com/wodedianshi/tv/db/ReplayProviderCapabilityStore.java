package com.wodedianshi.tv.db;

import com.wodedianshi.tv.EpgProgrammePolicy;
import com.wodedianshi.tv.ReplayCapabilityPolicy;
import com.wodedianshi.tv.ReplayProgrammeEligibility;
import com.wodedianshi.tv.ReplayProviderFailoverPlan;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Durable, explicit replay capability configuration for the single Room database. */
public final class ReplayProviderCapabilityStore {
    private final ReplayProviderCapabilityDao dao;

    public ReplayProviderCapabilityStore(ReplayProviderCapabilityDao dao) {
        if (dao == null) throw new IllegalArgumentException("dao is required");
        this.dao = dao;
    }

    public ReplayProviderCapabilityEntity put(String providerId, String channelId,
            String resolverId, long retentionMillis, boolean enabled, int priority,
            long updatedAtMillis) {
        String provider = clean(providerId), channel = clean(channelId), resolver = clean(resolverId);
        if (provider.isEmpty() || provider.length() > 200
                || channel.isEmpty() || channel.length() > 500
                || resolver.isEmpty() || resolver.length() > 200
                || retentionMillis <= 0L || updatedAtMillis <= 0L) {
            throw new IllegalArgumentException("Invalid replay capability configuration");
        }
        ReplayCapabilityPolicy.Capability checked = ReplayCapabilityPolicy.resolve(
                provider, channel, resolver, retentionMillis, enabled);
        if (enabled && !checked.isEnabled()) {
            throw new IllegalArgumentException("Replay capability is not valid");
        }
        ReplayProviderCapabilityEntity row = new ReplayProviderCapabilityEntity(
                provider, channel, resolver, retentionMillis, enabled, priority, updatedAtMillis);
        dao.upsert(row);
        return row;
    }

    public List<ReplayCapabilityPolicy.Capability> getForChannel(String channelId) {
        String channel = clean(channelId);
        if (channel.isEmpty()) return Collections.emptyList();
        List<ReplayProviderCapabilityEntity> rows = dao.getForChannel(channel);
        if (rows == null || rows.isEmpty()) return Collections.emptyList();
        List<ReplayCapabilityPolicy.Capability> result =
                new ArrayList<ReplayCapabilityPolicy.Capability>(rows.size());
        for (ReplayProviderCapabilityEntity row : rows) {
            if (row == null) continue;
            result.add(ReplayCapabilityPolicy.resolve(row.providerId, row.channelId,
                    row.resolverId, row.retentionMillis, row.enabled));
        }
        return Collections.unmodifiableList(result);
    }

    /** Builds eligible provider identities from the persisted explicit configuration. */
    public List<ReplayProgrammeEligibility.Eligible> getEligibleForProgramme(
            EpgProgrammePolicy.Programme programme, long nowMillis) {
        if (programme == null || clean(programme.channelId).isEmpty() || nowMillis <= 0L)
            return Collections.emptyList();
        List<ReplayProviderCapabilityEntity> rows = dao.getForChannel(programme.channelId);
        if (rows == null || rows.isEmpty()) return Collections.emptyList();
        List<ReplayProgrammeEligibility.Eligible> result =
                new ArrayList<ReplayProgrammeEligibility.Eligible>();
        for (ReplayProviderCapabilityEntity row : rows) {
            if (row == null) continue;
            ReplayCapabilityPolicy.Capability capability = ReplayCapabilityPolicy.resolve(
                    row.providerId, row.channelId, row.resolverId, row.retentionMillis, row.enabled);
            ReplayProgrammeEligibility.Result eligibility =
                    ReplayProgrammeEligibility.evaluate(programme, capability, nowMillis);
            if (eligibility.isEligible()) result.add(eligibility.eligible);
        }
        return Collections.unmodifiableList(result);
    }

    /** Candidate order is resolved by ReplayProviderFailoverPlan; lower priority runs first. */
    public List<ReplayProviderFailoverPlan.Candidate> getFailoverCandidates(String channelId) {
        String channel = clean(channelId);
        if (channel.isEmpty()) return Collections.emptyList();
        List<ReplayProviderCapabilityEntity> rows = dao.getForChannel(channel);
        if (rows == null || rows.isEmpty()) return Collections.emptyList();
        List<ReplayProviderFailoverPlan.Candidate> result =
                new ArrayList<ReplayProviderFailoverPlan.Candidate>(rows.size());
        for (ReplayProviderCapabilityEntity row : rows) {
            if (row == null) continue;
            result.add(new ReplayProviderFailoverPlan.Candidate(
                    row.providerId, row.priority, row.enabled, 0L));
        }
        return Collections.unmodifiableList(result);
    }

    public List<ReplayProviderCapabilityEntity> getEnabledConfigurations(String channelId) {
        String channel = clean(channelId);
        if (channel.isEmpty()) return Collections.emptyList();
        List<ReplayProviderCapabilityEntity> rows = dao.getEnabledForChannel(channel);
        return rows == null ? Collections.<ReplayProviderCapabilityEntity>emptyList()
                : Collections.unmodifiableList(new ArrayList<ReplayProviderCapabilityEntity>(rows));
    }

    public boolean setEnabled(String providerId, String channelId,
            boolean enabled, long updatedAtMillis) {
        String provider = clean(providerId), channel = clean(channelId);
        if (provider.isEmpty() || channel.isEmpty() || updatedAtMillis <= 0L) return false;
        ReplayProviderCapabilityEntity existing = dao.get(provider, channel);
        if (existing == null) return false;
        if (enabled && (clean(existing.resolverId).isEmpty() || existing.retentionMillis <= 0L))
            return false;
        return dao.setEnabled(provider, channel, enabled, updatedAtMillis) > 0;
    }

    public boolean delete(String providerId, String channelId) {
        String provider = clean(providerId), channel = clean(channelId);
        return !provider.isEmpty() && !channel.isEmpty() && dao.delete(provider, channel) > 0;
    }

    private static String clean(String value) { return value == null ? "" : value.trim(); }
}
