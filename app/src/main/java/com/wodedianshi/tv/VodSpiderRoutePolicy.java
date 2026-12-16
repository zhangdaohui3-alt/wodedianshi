package com.wodedianshi.tv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Keeps same-episode Spider lines available for automatic playback failover. */
public final class VodSpiderRoutePolicy {
    public static final class Candidate {
        public final String lineName;
        public final String episodeName;
        public final String episodeId;

        private Candidate(String lineName, String episodeName, String episodeId) {
            this.lineName = lineName;
            this.episodeName = episodeName;
            this.episodeId = episodeId;
        }
    }

    private VodSpiderRoutePolicy() {}

    /** Returns every distinct line for the same normalized episode, preserving provider order. */
    public static List<Candidate> candidatesForEpisode(
            List<VodSpiderEpisodeParser.Line> lines, String episodeName) {
        return candidatesForEpisode(lines, null, episodeName, -1);
    }

    /**
     * Matches exact episode labels first. If a provider changes labels between lines,
     * uses the selected episode's ordinal as a fallback so a valid alternate line
     * is not silently discarded.
     */
    public static List<Candidate> candidatesForEpisode(
            List<VodSpiderEpisodeParser.Line> lines, String currentLineName,
            String episodeName, int episodeIndex) {
        if (lines == null || lines.isEmpty()) return Collections.emptyList();
        String target = normalize(episodeName);
        if (target.isEmpty()) return Collections.emptyList();
        ArrayList<Candidate> result = new ArrayList<>();
        for (VodSpiderEpisodeParser.Line line : lines) {
            if (line == null || line.episodes == null || line.episodes.isEmpty()) continue;
            VodSpiderEpisodeParser.Episode selected = null;
            if (line.name != null && line.name.equals(currentLineName)
                    && episodeIndex >= 0 && episodeIndex < line.episodes.size()) {
                VodSpiderEpisodeParser.Episode atIndex = line.episodes.get(episodeIndex);
                if (atIndex != null && target.equals(normalize(atIndex.name))) selected = atIndex;
            }
            if (selected == null) {
                for (VodSpiderEpisodeParser.Episode episode : line.episodes) {
                    if (episode != null && target.equals(normalize(episode.name))) {
                        selected = episode;
                        break;
                    }
                }
            }
            if (selected == null && episodeIndex >= 0 && episodeIndex < line.episodes.size()) {
                selected = line.episodes.get(episodeIndex);
            }
            if (selected == null || selected.id == null || selected.id.trim().isEmpty()) continue;
            boolean duplicate = false;
            for (Candidate existing : result) {
                if (existing.lineName.equals(line.name)
                        && existing.episodeId.equals(selected.id)) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) result.add(new Candidate(line.name, selected.name, selected.id));
        }
        return Collections.unmodifiableList(result);
    }

    /** Finds the route after the active line/episode pair; unknown current routes start at zero. */
    public static int nextCandidateIndex(List<Candidate> candidates,
                                         String currentLine, String currentEpisodeId) {
        if (candidates == null || candidates.isEmpty()) return -1;
        int current = -1;
        for (int i = 0; i < candidates.size(); i++) {
            Candidate candidate = candidates.get(i);
            if (candidate != null
                    && equals(candidate.lineName, currentLine)
                    && equals(candidate.episodeId, currentEpisodeId)) {
                current = i;
                break;
            }
        }
        int next = current < 0 ? 0 : current + 1;
        while (next < candidates.size()) {
            Candidate candidate = candidates.get(next);
            if (candidate != null && candidate.lineName != null
                    && !candidate.lineName.trim().isEmpty()
                    && candidate.episodeId != null && !candidate.episodeId.trim().isEmpty()) {
                return next;
            }
            next++;
        }
        return -1;
    }

    private static boolean equals(String left, String right) {
        return left == null ? right == null : left.equals(right);
    }

    private static String normalize(String value) {
        if (value == null) return "";
        return value.trim().replaceAll("\\s+", "").toLowerCase(Locale.ROOT)
                .replace('：', ':').replace('（', '(').replace('）', ')');
    }
}
