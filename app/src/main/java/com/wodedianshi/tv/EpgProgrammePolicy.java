package com.wodedianshi.tv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Provider-neutral normalization and reconciliation for EPG programme rows.
 *
 * Times are UTC epoch milliseconds. Channel identity must already have been
 * resolved by ChannelIdentityPolicy; display names are never used as channel
 * identity here. This class does not infer replay availability.
 */
public final class EpgProgrammePolicy {
    private EpgProgrammePolicy() {}

    public static final class Programme {
        public final String channelId;
        public final String title;
        public final long startMillis;
        public final long endMillis;
        public final String description;
        public final String providerProgrammeId;

        public Programme(String channelId, String title, long startMillis,
                long endMillis, String description, String providerProgrammeId) {
            this.channelId = channelId;
            this.title = title;
            this.startMillis = startMillis;
            this.endMillis = endMillis;
            this.description = description;
            this.providerProgrammeId = providerProgrammeId;
        }

        public long durationMillis() {
            return endMillis - startMillis;
        }
    }

    /**
     * Drops malformed rows, normalizes text, merges duplicate programme
     * identities and returns a stable chronological list.
     *
     * Duplicate identity is (resolved channel ID, start time, normalized
     * case-insensitive title). The longest reported end time is retained;
     * descriptive metadata is merged deterministically. Distinct start times
     * are never collapsed merely because programme titles match.
     */
    public static List<Programme> normalizeAndMerge(List<Programme> input) {
        if (input == null || input.isEmpty()) return Collections.emptyList();

        Map<Identity, Programme> merged = new LinkedHashMap<>();
        for (Programme raw : input) {
            Programme normalized = normalize(raw);
            if (normalized == null) continue;
            Identity identity = new Identity(normalized);
            Programme previous = merged.get(identity);
            merged.put(identity, previous == null
                    ? normalized : merge(previous, normalized));
        }

        List<Programme> result = new ArrayList<>(merged.values());
        Collections.sort(result, new Comparator<Programme>() {
            @Override public int compare(Programme left, Programme right) {
                int byStart = Long.compare(left.startMillis, right.startMillis);
                if (byStart != 0) return byStart;
                int byChannel = left.channelId.compareTo(right.channelId);
                if (byChannel != 0) return byChannel;
                return left.title.compareToIgnoreCase(right.title);
            }
        });
        return Collections.unmodifiableList(result);
    }

    private static Programme normalize(Programme raw) {
        if (raw == null || raw.channelId == null || raw.title == null) return null;
        String channelId = raw.channelId.trim();
        String title = cleanText(raw.title);
        if (channelId.isEmpty() || title.isEmpty()) return null;
        if (raw.startMillis < 0L || raw.endMillis <= raw.startMillis) return null;
        return new Programme(channelId, title, raw.startMillis, raw.endMillis,
                cleanText(raw.description), cleanText(raw.providerProgrammeId));
    }

    private static Programme merge(Programme left, Programme right) {
        long end = Math.max(left.endMillis, right.endMillis);
        String description = betterText(left.description, right.description);
        String providerId = betterText(left.providerProgrammeId, right.providerProgrammeId);
        String title = betterText(left.title, right.title);
        return new Programme(left.channelId, title, left.startMillis,
                end, description, providerId);
    }

    private static String betterText(String left, String right) {
        if (left == null || left.isEmpty()) return right == null ? "" : right;
        if (right == null || right.isEmpty()) return left;
        if (right.length() > left.length()) return right;
        if (left.length() > right.length()) return left;
        return left.compareTo(right) <= 0 ? left : right;
    }

    private static String cleanText(String value) {
        if (value == null) return "";
        StringBuilder out = new StringBuilder(value.length());
        boolean pendingSpace = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\u200B' || c == '\uFEFF' || c == '\u2060') continue;
            if (Character.isWhitespace(c) || Character.isSpaceChar(c)) {
                pendingSpace = out.length() > 0;
            } else {
                if (pendingSpace) out.append(' ');
                out.append(c);
                pendingSpace = false;
            }
        }
        return out.toString().trim();
    }

    private static final class Identity {
        final String channelId;
        final String title;
        final long startMillis;

        Identity(Programme programme) {
            channelId = programme.channelId;
            title = programme.title.toLowerCase(java.util.Locale.ROOT);
            startMillis = programme.startMillis;
        }

        @Override public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof Identity)) return false;
            Identity that = (Identity) other;
            return startMillis == that.startMillis
                    && channelId.equals(that.channelId) && title.equals(that.title);
        }

        @Override public int hashCode() {
            int result = channelId.hashCode();
            result = 31 * result + title.hashCode();
            result = 31 * result + (int) (startMillis ^ (startMillis >>> 32));
            return result;
        }
    }
}
