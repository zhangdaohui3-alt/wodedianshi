package com.wodedianshi.tv;

import android.content.Context;
import android.content.SharedPreferences;

import com.wodedianshi.domain.SystemIntelligenceCoordinator;
import com.wodedianshi.domain.core.recovery.ModuleRecoveryPolicy;

import java.util.HashSet;
import java.util.Set;

/**
 * Connects the shared module-recovery decision policy to the existing VOD source
 * health circuit. It does not own scheduling or duplicate source state storage.
 */
final class VodSourceRecoveryAdapter {
    private static final String PREFS = "mytv";
    private static final String SAFE_MODE_IDS = "vod_source_recovery_safe_mode_ids";

    private VodSourceRecoveryAdapter() {}

    static ModuleRecoveryPolicy.Decision evaluate(
            Context context, String sourceId, VodSourceHealthPolicy.Snapshot health,
            boolean playbackActive, long nowMs) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> storedIds = prefs.getStringSet(
                SAFE_MODE_IDS, java.util.Collections.<String>emptySet());
        Set<String> safeIds = new HashSet<>(storedIds == null
                ? java.util.Collections.<String>emptySet() : storedIds);
        boolean safeMode = sourceId != null && safeIds.contains(sourceId);
        int failures = health == null ? 0 : health.consecutiveFailures;
        long cooldownUntil = health == null ? 0L : health.nextAttemptAtMs;
        ModuleRecoveryPolicy.Decision decision = SystemIntelligenceCoordinator.decideModuleRecovery(
                new ModuleRecoveryPolicy.Input(
                        ModuleRecoveryPolicy.FailureKind.TRANSIENT_IO,
                        failures, nowMs, cooldownUntil, playbackActive, true,
                        safeMode, false));
        if (decision.action == ModuleRecoveryPolicy.Action.ENTER_SAFE_MODE
                && sourceId != null && !sourceId.trim().isEmpty()) {
            safeIds.add(sourceId);
            prefs.edit().putStringSet(SAFE_MODE_IDS, safeIds)
                    .putString("vod_source_recovery_status",
                            "影视源 " + sourceId + " 连续自动修复失败，已暂停自动探测；手动重新启用可解除")
                    .apply();
        }
        return decision;
    }

    static boolean isInSafeMode(Context context, String sourceId) {
        if (sourceId == null || sourceId.trim().isEmpty()) return false;
        Set<String> safeIds = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getStringSet(SAFE_MODE_IDS, java.util.Collections.<String>emptySet());
        return safeIds != null && safeIds.contains(sourceId);
    }

    /** A deliberate user enable/disable action resets the source's repair circuit. */
    static void clearSafeMode(Context context, String sourceId) {
        if (sourceId == null || sourceId.trim().isEmpty()) return;
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> storedIds = prefs.getStringSet(
                SAFE_MODE_IDS, java.util.Collections.<String>emptySet());
        Set<String> safeIds = new HashSet<>(storedIds == null
                ? java.util.Collections.<String>emptySet() : storedIds);
        if (safeIds.remove(sourceId)) {
            prefs.edit().putStringSet(SAFE_MODE_IDS, safeIds)
                    .putString("vod_source_recovery_status", "手动操作已解除对应影视源安全暂停")
                    .apply();
        }
    }
}
