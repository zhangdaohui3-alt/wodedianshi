package com.wodedianshi.tv;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Searches enabled CMS sources concurrently with a bounded caller-owned pool.
 * Results are grouped by normalized title while retaining every source/line choice.
 * Invoke from a worker thread. A timeout returns partial results and cancels pending work.
 */
public final class TVBoxSearchCoordinator {
    private final TVBoxCmsClient client;

    public TVBoxSearchCoordinator() {
        this(new TVBoxCmsClient());
    }

    TVBoxSearchCoordinator(TVBoxCmsClient client) {
        if (client == null) throw new IllegalArgumentException("CMS client is required");
        this.client = client;
    }

    public static final class Candidate {
        public final String sourceKey;
        public final String sourceName;
        public final TVBoxCmsResponseParser.Video video;

        private Candidate(TVBoxConfigParser.Site source, TVBoxCmsResponseParser.Video video) {
            this.sourceKey = source.key;
            this.sourceName = source.name;
            this.video = video;
        }
    }

    public static final class Result {
        public final String title;
        public final List<Candidate> candidates;

        private Result(String title, List<Candidate> candidates) {
            this.title = title;
            this.candidates = Collections.unmodifiableList(new ArrayList<>(candidates));
        }
    }

    public static final class SearchPage {
        public final List<Result> results;
        public final int attemptedSources;
        public final int successfulSources;
        public final int failedSources;
        public final boolean timedOut;

        private SearchPage(List<Result> results, int attempted, int successful,
                           int failed, boolean timedOut) {
            this.results = Collections.unmodifiableList(new ArrayList<>(results));
            this.attemptedSources = attempted;
            this.successfulSources = successful;
            this.failedSources = failed;
            this.timedOut = timedOut;
        }
    }

    private static final class SourceOutcome {
        final TVBoxConfigParser.Site source;
        final TVBoxCmsResponseParser.Page page;
        final IOException ioError;
        final RuntimeException runtimeError;

        SourceOutcome(TVBoxConfigParser.Site source, TVBoxCmsResponseParser.Page page,
                      IOException ioError, RuntimeException runtimeError) {
            this.source = source;
            this.page = page;
            this.ioError = ioError;
            this.runtimeError = runtimeError;
        }

        boolean succeeded() { return page != null; }
    }

    public SearchPage search(List<TVBoxConfigParser.Site> sites, String keyword, int page,
                             ExecutorService executor, long timeoutMs) {
        if (keyword == null || keyword.trim().isEmpty()) {
            throw new IllegalArgumentException("Search keyword is empty");
        }
        if (executor == null) throw new IllegalArgumentException("Executor is required");
        if (timeoutMs <= 0) throw new IllegalArgumentException("Timeout must be positive");

        List<TVBoxConfigParser.Site> eligible = new ArrayList<>();
        if (sites != null) {
            for (TVBoxConfigParser.Site site : sites) {
                if (site != null && site.searchable
                        && TVBoxSourcePolicy.supportsCmsType(site.type)
                        && TVBoxSourcePolicy.isHttpEndpoint(site.api)) eligible.add(site);
            }
        }

        CompletionService<SourceOutcome> completion = new ExecutorCompletionService<>(executor);
        List<Future<SourceOutcome>> pending = new ArrayList<>();
        for (TVBoxConfigParser.Site site : eligible) {
            pending.add(completion.submit(() -> {
                try {
                    return new SourceOutcome(site, client.search(site, keyword, page), null, null);
                } catch (IOException error) {
                    return new SourceOutcome(site, null, error, null);
                } catch (RuntimeException error) {
                    return new SourceOutcome(site, null, null, error);
                }
            }));
        }

        List<Candidate> candidates = new ArrayList<>();
        int completed = 0;
        int successful = 0;
        int failed = 0;
        boolean timedOut = false;
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        while (completed < pending.size()) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                timedOut = true;
                break;
            }
            try {
                Future<SourceOutcome> future = completion.poll(remaining, TimeUnit.NANOSECONDS);
                if (future == null) {
                    timedOut = true;
                    break;
                }
                completed++;
                SourceOutcome outcome = future.get();
                if (outcome.succeeded()) {
                    successful++;
                    for (TVBoxCmsResponseParser.Video video : outcome.page.videos) {
                        if (video != null && video.hasPlaybackCandidate()) {
                            candidates.add(new Candidate(outcome.source, video));
                        }
                    }
                } else {
                    failed++;
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                timedOut = true;
                break;
            } catch (ExecutionException | RuntimeException error) {
                failed++;
                completed++;
            }
        }

        if (completed < pending.size()) {
            for (Future<SourceOutcome> future : pending) {
                if (!future.isDone()) future.cancel(true);
            }
            failed += pending.size() - completed;
        }
        return new SearchPage(mergeCandidates(candidates), eligible.size(),
                successful, failed, timedOut);
    }

    static List<Result> mergeCandidates(List<Candidate> candidates) {
        Map<String, List<Candidate>> grouped = new LinkedHashMap<>();
        Map<String, String> titles = new LinkedHashMap<>();
        if (candidates != null) {
            for (Candidate candidate : candidates) {
                if (candidate == null || candidate.video == null
                        || !candidate.video.hasPlaybackCandidate()) continue;
                String title = candidate.video.title == null ? "" : candidate.video.title.trim();
                String key = normalizeTitle(title);
                if (key.isEmpty()) continue;
                List<Candidate> group = grouped.get(key);
                if (group == null) {
                    group = new ArrayList<>();
                    grouped.put(key, group);
                    titles.put(key, title);
                }
                boolean duplicateSource = false;
                for (Candidate existing : group) {
                    if (existing.sourceKey.equals(candidate.sourceKey)
                            && existing.video.id.equals(candidate.video.id)) {
                        duplicateSource = true;
                        break;
                    }
                }
                if (!duplicateSource) group.add(candidate);
            }
        }
        List<Result> results = new ArrayList<>();
        for (Map.Entry<String, List<Candidate>> entry : grouped.entrySet()) {
            results.add(new Result(titles.get(entry.getKey()), entry.getValue()));
        }
        return results;
    }

    static String normalizeTitle(String title) {
        if (title == null) return "";
        return title.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[\\p{P}\\p{Z}\\s]+", "");
    }
}
