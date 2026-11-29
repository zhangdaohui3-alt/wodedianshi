package com.wodedianshi.tv;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Bounded, URL-free diagnostics for the mainland local-channel discovery funnel.
 * Counts candidates after page de-duplication, fresh preflight passes, distinct
 * accepted merge identities, and rows in the catalogue snapshot being committed.
 */
final class ProvinceDiscoveryFunnel {
    private static final class Counts {
        int candidates;
        int preflightPassed;
        int reusedPreflight;
        int catalogueRows;
        final Set<String> acceptedIdentities = new LinkedHashSet<>();
    }

    private final Map<String, Counts> provinces = new LinkedHashMap<>();
    private int unresolvedCandidates;
    private int conflictingCandidates;

    private static String province(String name, String group, String tvgName, String tvgId) {
        String metadata = safe(name) + " " + safe(group) + " " + safe(tvgName) + " " + safe(tvgId);
        return ChannelNamePolicy.provinceForLocalChannel(metadata);
    }

    private static String safe(String value) { return value == null ? "" : value; }

    private Counts counts(String province) {
        Counts value = provinces.get(province);
        if (value == null) {
            value = new Counts();
            provinces.put(province, value);
        }
        return value;
    }

    void candidate(String name, String group, String tvgName, String tvgId) {
        String metadata = safe(name) + " " + safe(group) + " " + safe(tvgName) + " " + safe(tvgId);
        String evidence = ChannelNamePolicy.localProvinceEvidence(metadata);
        if (evidence == null) {
            conflictingCandidates++;
        } else if (evidence.isEmpty()) {
            unresolvedCandidates++;
        } else {
            counts(evidence).candidates++;
        }
    }

    void preflightPassed(String name, String group, String tvgName, String tvgId) {
        String province = province(name, group, tvgName, tvgId);
        if (!province.isEmpty()) counts(province).preflightPassed++;
    }

    void reusedPreflight(String name, String group, String tvgName, String tvgId) {
        String province = province(name, group, tvgName, tvgId);
        if (!province.isEmpty()) counts(province).reusedPreflight++;
    }

    void accepted(String name, String group, String tvgName, String tvgId, String mergeIdentity) {
        String province = province(name, group, tvgName, tvgId);
        if (!province.isEmpty() && mergeIdentity != null && !mergeIdentity.isEmpty())
            counts(province).acceptedIdentities.add(mergeIdentity);
    }

    void catalogueRow(String name, String group, String tvgName, String tvgId) {
        String province = province(name, group, tvgName, tvgId);
        if (!province.isEmpty()) counts(province).catalogueRows++;
    }

    String summary() {
        StringBuilder out = new StringBuilder("province_funnel");
        for (Map.Entry<String, Counts> entry : provinces.entrySet()) {
            Counts c = entry.getValue();
            if (c.candidates == 0 && c.preflightPassed == 0 && c.reusedPreflight == 0
                    && c.acceptedIdentities.isEmpty() && c.catalogueRows == 0) continue;
            out.append(" [").append(entry.getKey())
                    .append(" candidates=").append(c.candidates)
                    .append(" preflight_pass=").append(c.preflightPassed)
                    .append(" preflight_reused=").append(c.reusedPreflight)
                    .append(" unique_accepted=").append(c.acceptedIdentities.size())
                    .append(" catalogue_rows=").append(c.catalogueRows).append("]");
        }
        out.append(" unresolved_candidates=").append(unresolvedCandidates)
                .append(" conflicting_candidates=").append(conflictingCandidates);
        return out.toString();
    }
}
