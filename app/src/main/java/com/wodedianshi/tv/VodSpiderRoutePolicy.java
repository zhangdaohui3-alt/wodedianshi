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
        if (lines == null || lines.isEmpty()) return Collections.emptyList();
        String target = normalize(episodeName);
        if (target.isEmpty()) return Collections.emptyList();
        ArrayList<Candidate> result = new ArrayList<>();
        for (VodSpiderEpisodeParser.Line line : lines) {
            if (line == null || line.episodes == null) continue;
            for (VodSpiderEpisodeParser.Episode episode : line.episodes) {
                if (episode == null || !target.equals(normalize(episode.name))
                        || episode.id == null || episode.id.trim().isEmpty()) continue;
                boolean duplicate = false;
                for (Candidate existing : result) {
                    if (existing.lineName.equals(line.name)
                            && existing.episodeId.equals(episode.id)) {
                        duplicate = true;
                        break;
                    }
                }
                if (!duplicate) result.add(new Candidate(line.name, episode.name, episode.id));
            }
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
