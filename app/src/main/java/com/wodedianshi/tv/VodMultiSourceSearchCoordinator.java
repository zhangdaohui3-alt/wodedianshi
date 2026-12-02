package com.wodedianshi.tv;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.LinkedHashSet;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Bounded parallel search across independent TVBox CMS sources.
 * A failed or slow source is recorded and never blocks successful sources.
 */
public final class VodMultiSourceSearchCoordinator {
    public static final int MAX_PARALLEL_SOURCES = 8;
    public static final int MAX_INPUT_SOURCES = 32;
    public static final long DEFAULT_TIMEOUT_MS = 4500L;

    public interface Searcher {
        List<TvBoxCmsApiAdapter.VodItem> search(
                VodSourceDefinitionParser.Source source, String keyword, int page, int pageSize)
                throws Exception;
    }

    public static final class SourceFailure {
        public final String sourceId;
        public final String sourceName;
        public final String reason;
        SourceFailure(String id, String name, String reason) {
            sourceId=id; sourceName=name; this.reason=reason;
        }
    }

    public static final class Movie {
        public final String title;
        public final int releaseYear;
        public final VodCatalogIdentityPolicy.MediaType mediaType;
        public final List<SourceResult> sources;
        Movie(TvBoxCmsApiAdapter.VodItem item,
              VodCatalogIdentityPolicy.MediaType type, List<SourceResult> sourceResults) {
            title=item.name; releaseYear=parseYear(item.year); mediaType=type;
            this.sources=Collections.unmodifiableList(new ArrayList<>(sourceResults));
        }
    }

    public static final class SourceResult {
        public final String sourceId, sourceName;
        public final TvBoxCmsApiAdapter.VodItem item;
        SourceResult(VodSourceDefinitionParser.Source source, TvBoxCmsApiAdapter.VodItem item) {
            sourceId=source.id; sourceName=source.name; this.item=item;
        }
    }

    public static final class SearchResult {
        public final List<Movie> movies;
        public final List<SourceFailure> failures;
        public final int searchedSources;
        public final int timedOutSources;
        SearchResult(List<Movie> movies, List<SourceFailure> failures,
                     int searchedSources, int timedOutSources) {
            this.movies=Collections.unmodifiableList(new ArrayList<>(movies));
            this.failures=Collections.unmodifiableList(new ArrayList<>(failures));
            this.searchedSources=searchedSources; this.timedOutSources=timedOutSources;
        }
    }

    private static final class Completed {
        final VodSourceDefinitionParser.Source source;
        final List<TvBoxCmsApiAdapter.VodItem> items;
        final Exception error;
        final long latencyMillis;
        Completed(VodSourceDefinitionParser.Source source,
                  List<TvBoxCmsApiAdapter.VodItem> items, long latencyMillis, Exception error) {
            this.source=source; this.items=items; this.latencyMillis=latencyMillis;
            this.error=error;
        }
    }

    private VodMultiSourceSearchCoordinator() {}

    public static SearchResult search(List<VodSourceDefinitionParser.Source> input,
                                      String keyword, int page, int pageSize,
                                      long timeoutMs, Searcher searcher) {
        return search(input,keyword,page,pageSize,timeoutMs,searcher,null);
    }

    public static SearchResult search(List<VodSourceDefinitionParser.Source> input,
                                      String keyword, int page, int pageSize,
                                      long timeoutMs, Searcher searcher,
                                      VodSourceHealthTracker healthTracker) {
        if (searcher==null) throw new IllegalArgumentException("searcher is required");
        String query=keyword==null?"":keyword.trim();
        if (query.isEmpty()) throw new IllegalArgumentException("搜索关键词不能为空");
        if (input==null || input.isEmpty()) return new SearchResult(
                Collections.<Movie>emptyList(),Collections.<SourceFailure>emptyList(),0,0);
        long timeout=Math.max(250L,Math.min(30000L,timeoutMs));
        ArrayList<VodSourceDefinitionParser.Source> eligible=new ArrayList<>();
        ArrayList<SourceFailure> cooldownFailures=new ArrayList<>();
        Set<String> seenSourceIds=new LinkedHashSet<>();
        for (VodSourceDefinitionParser.Source source:input) {
            if (source!=null && source.kind==VodSourceDefinitionParser.Kind.TVBOX_API
                    && source.searchable && !source.id.isEmpty()
                    && seenSourceIds.add(source.id) && eligible.size()<MAX_INPUT_SOURCES) {
                if(healthTracker!=null && !healthTracker.tryAcquire(source.id)) {
                    cooldownFailures.add(new SourceFailure(source.id,source.name,"来源处于冷却或停用状态"));
                    continue;
                }
                eligible.add(source);
            }
        }
        if (eligible.isEmpty()) return new SearchResult(Collections.<Movie>emptyList(),
                cooldownFailures,0,0);

        int workers=Math.min(MAX_PARALLEL_SOURCES,eligible.size());
        ExecutorService executor=Executors.newFixedThreadPool(workers);
        CompletionService<Completed> completion=new ExecutorCompletionService<>(executor);
        ArrayList<Future<Completed>> futures=new ArrayList<>();
        long deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(timeout);
        for (final VodSourceDefinitionParser.Source source:eligible) {
            futures.add(completion.submit(new Callable<Completed>() {
                @Override public Completed call() {
                    try {
                        long started=System.nanoTime();
                        List<TvBoxCmsApiAdapter.VodItem> items=searcher.search(source,query,
                                Math.max(1,page),Math.max(1,Math.min(100,pageSize)));
                        long latency=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started);
                        return new Completed(source,items==null?Collections.<TvBoxCmsApiAdapter.VodItem>emptyList():items,latency,null);
                    } catch (Exception error) {
                        return new Completed(source,Collections.<TvBoxCmsApiAdapter.VodItem>emptyList(),0L,error);
                    }
                }
            }));
        }

        ArrayList<SourceFailure> failures=new ArrayList<>(cooldownFailures);
        ArrayList<Movie> movies=new ArrayList<>();
        int received=0, timedOut=0;
        Set<String> completedSourceIds=new HashSet<>();
        try {
            while(received<eligible.size()) {
                long remaining=deadline-System.nanoTime();
                if(remaining<=0) break;
                Future<Completed> future=completion.poll(remaining,TimeUnit.NANOSECONDS);
                if(future==null) break;
                received++;
                Completed done=future.get();
                completedSourceIds.add(done.source.id);
                if(done.error!=null) {
                    if(healthTracker!=null) healthTracker.recordFailure(
                            done.source.id,classifyFailure(done.error));
                    failures.add(new SourceFailure(done.source.id,done.source.name,
                            safeReason(done.error)));
                    continue;
                }
                if(healthTracker!=null) healthTracker.recordProbeSuccess(
                        done.source.id,done.latencyMillis);
                for(TvBoxCmsApiAdapter.VodItem item:done.items) addOrMerge(movies,done.source,item);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception unexpected) {
            failures.add(new SourceFailure("","搜索协调器","结果收集失败"));
        } finally {
            for(int i=0;i<futures.size();i++) {
                Future<Completed> future=futures.get(i);
                VodSourceDefinitionParser.Source source=eligible.get(i);
                if(completedSourceIds.contains(source.id)) continue;
                if(future.isDone() && !future.isCancelled()) {
                    try {
                        Completed done=future.get();
                        completedSourceIds.add(done.source.id);
                        if(done.error!=null) {
                            if(healthTracker!=null) healthTracker.recordFailure(
                                    done.source.id,classifyFailure(done.error));
                            failures.add(new SourceFailure(done.source.id,done.source.name,
                                    safeReason(done.error)));
                        } else {
                            if(healthTracker!=null) healthTracker.recordProbeSuccess(
                                    done.source.id,done.latencyMillis);
                            for(TvBoxCmsApiAdapter.VodItem item:done.items)
                                addOrMerge(movies,done.source,item);
                        }
                    } catch(Exception error) {
                        failures.add(new SourceFailure(source.id,source.name,safeReason(error)));
                    }
                } else {
                    future.cancel(true);
                    if(healthTracker!=null) healthTracker.recordFailure(
                            source.id,VodSourceHealthTracker.FailureKind.TIMEOUT);
                    timedOut++;
                    failures.add(new SourceFailure(source.id,source.name,"请求超时或被取消"));
                }
            }
            executor.shutdownNow();
        }
        return new SearchResult(movies,failures,completedSourceIds.size(),timedOut);
    }

    private static void addOrMerge(List<Movie> movies, VodSourceDefinitionParser.Source source,
                                   TvBoxCmsApiAdapter.VodItem item) {
        VodCatalogIdentityPolicy.MediaType type=mediaType(item.category);
        VodCatalogIdentityPolicy.Candidate candidate=candidate(item,type);
        for(int i=0;i<movies.size();i++) {
            Movie existing=movies.get(i);
            if(VodCatalogIdentityPolicy.canMerge(candidate,
                    candidate(existing.sources.get(0).item,existing.mediaType))) {
                ArrayList<SourceResult> merged=new ArrayList<>(existing.sources);
                boolean sourceMerged=false;
                String incomingItemId=safeItemId(item);
                for(int j=0;j<merged.size();j++) {
                    SourceResult sr=merged.get(j);
                    if(!source.id.equals(sr.sourceId)) continue;
                    // A CMS source can return multiple provider records for one canonical
                    // work (alternate IDs, seasons/cuts, or duplicate catalogue entries).
                    // Merge routes only when the provider identity is exactly the same;
                    // otherwise keep a separate source-item link so detail lookup remains possible.
                    if(!incomingItemId.isEmpty()
                            && incomingItemId.equals(safeItemId(sr.item))) {
                        merged.set(j,new SourceResult(source,mergeItems(sr.item,item)));
                        sourceMerged=true;
                        break;
                    }
                }
                if(!sourceMerged) merged.add(new SourceResult(source,item));
                TvBoxCmsApiAdapter.VodItem representative=bestMetadata(
                        existing.sources.get(0).item,item);
                movies.set(i,new Movie(representative, existing.mediaType, merged));
                return;
            }
        }
        movies.add(new Movie(item,type,Collections.singletonList(new SourceResult(source,item))));
    }

    private static VodSourceHealthTracker.FailureKind classifyFailure(Exception error) {
        if(error instanceof java.net.SocketTimeoutException
                || error instanceof java.util.concurrent.TimeoutException)
            return VodSourceHealthTracker.FailureKind.TIMEOUT;
        String message=error.getMessage()==null?"":error.getMessage().toLowerCase(java.util.Locale.ROOT);
        if(message.contains("429") || message.contains("rate limit"))
            return VodSourceHealthTracker.FailureKind.RATE_LIMIT;
        if(error instanceof IllegalArgumentException)
            return VodSourceHealthTracker.FailureKind.INVALID_CONFIG;
        return VodSourceHealthTracker.FailureKind.NETWORK;
    }

    private static TvBoxCmsApiAdapter.VodItem mergeItems(
            TvBoxCmsApiAdapter.VodItem first, TvBoxCmsApiAdapter.VodItem second) {
        ArrayList<TvBoxCmsApiAdapter.PlayLine> lines =
                new ArrayList<>(first.playLines);
        for(TvBoxCmsApiAdapter.PlayLine incoming:second.playLines) {
            int match=-1;
            for(int i=0;i<lines.size();i++) {
                if(lines.get(i).sourceName.equalsIgnoreCase(incoming.sourceName)) {
                    match=i; break;
                }
            }
            if(match<0) {
                lines.add(incoming);
                continue;
            }
            ArrayList<TvBoxCmsApiAdapter.Episode> episodes =
                    new ArrayList<>(lines.get(match).episodes);
            Set<String> urls=new HashSet<>();
            for(TvBoxCmsApiAdapter.Episode episode:episodes) urls.add(episode.url);
            for(TvBoxCmsApiAdapter.Episode episode:incoming.episodes) {
                if(urls.add(episode.url)) episodes.add(episode);
            }
            lines.set(match,new TvBoxCmsApiAdapter.PlayLine(
                    lines.get(match).sourceName,episodes));
        }
        TvBoxCmsApiAdapter.VodItem metadata=bestMetadata(first,second);
        return new TvBoxCmsApiAdapter.VodItem(
                first.id, metadata.name, metadata.poster, metadata.remarks,
                metadata.year, metadata.area, metadata.category, metadata.content, lines);
    }

    private static TvBoxCmsApiAdapter.VodItem bestMetadata(
            TvBoxCmsApiAdapter.VodItem first, TvBoxCmsApiAdapter.VodItem second) {
        return metadataScore(second)>metadataScore(first)?second:first;
    }

    private static int metadataScore(TvBoxCmsApiAdapter.VodItem item) {
        int score=0;
        if(!isBlank(item.name)) score+=2;
        if(!isBlank(item.poster)) score+=3;
        if(!isBlank(item.remarks)) score++;
        if(!isBlank(item.year)) score+=2;
        if(!isBlank(item.area)) score++;
        if(!isBlank(item.category)) score++;
        if(!isBlank(item.content)) score+=2;
        if(!item.playLines.isEmpty()) score+=2;
        return score;
    }

    private static String safeItemId(TvBoxCmsApiAdapter.VodItem item) {
        return item==null || item.id==null ? "" : item.id.trim();
    }

    private static boolean isBlank(String value) {
        return value==null || value.trim().isEmpty();
    }

    private static VodCatalogIdentityPolicy.Candidate candidate(TvBoxCmsApiAdapter.VodItem item,
            VodCatalogIdentityPolicy.MediaType type) {
        return new VodCatalogIdentityPolicy.Candidate(type,item.name,
                Collections.<String>emptyList(),parseYear(item.year),0L,
                Collections.<String,String>emptyMap());
    }

    private static VodCatalogIdentityPolicy.MediaType mediaType(String category) {
        String value=category==null?"":category.toLowerCase(java.util.Locale.ROOT);
        if(contains(value,"电视剧","连续剧","国产剧","港台剧","日韩剧","欧美剧","series","剧集","tv series"))
            return VodCatalogIdentityPolicy.MediaType.SERIES;
        if(contains(value,"纪录","documentary"))
            return VodCatalogIdentityPolicy.MediaType.DOCUMENTARY;
        if(contains(value,"动漫","动画","anime","animation"))
            return VodCatalogIdentityPolicy.MediaType.ANIMATION;
        if(contains(value,"综艺","variety","真人秀"))
            return VodCatalogIdentityPolicy.MediaType.VARIETY;
        if(contains(value,"电影","movie","film","动作片","喜剧片","爱情片","科幻片",
                "恐怖片","战争片","犯罪片","悬疑片","剧情片","冒险片","奇幻片",
                "惊悚片","动画电影","纪录片电影"))
            return VodCatalogIdentityPolicy.MediaType.MOVIE;
        return VodCatalogIdentityPolicy.MediaType.UNKNOWN;
    }

    private static boolean contains(String value,String... terms) {
        for(String term:terms) if(value.contains(term)) return true;
        return false;
    }

    private static int parseYear(String value) {
        if(value==null) return 0;
        for(int i=0;i+3<value.length();i++) {
            String part=value.substring(i,i+4);
            if(part.matches("(19|20|21)[0-9]{2}")) {
                try { return Integer.parseInt(part); } catch(NumberFormatException ignored) {}
            }
        }
        return 0;
    }

    private static String safeReason(Exception error) {
        String message=error.getMessage();
        if(message==null || message.trim().isEmpty()) return error.getClass().getSimpleName();
        return message.length()>160?message.substring(0,160):message;
    }
}
