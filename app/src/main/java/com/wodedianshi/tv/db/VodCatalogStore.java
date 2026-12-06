package com.wodedianshi.tv.db;

import com.wodedianshi.tv.TvBoxCmsApiAdapter;
import com.wodedianshi.tv.VodCatalogIdentityPolicy;
import com.wodedianshi.tv.VodMultiSourceSearchCoordinator;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Persists canonical search hits and their source-specific playback routes. */
public final class VodCatalogStore {
    private final VodCatalogDao dao;

    public VodCatalogStore(VodCatalogDao dao) {
        if(dao==null) throw new IllegalArgumentException("catalogue DAO is required");
        this.dao=dao;
    }

    public int persist(VodMultiSourceSearchCoordinator.SearchResult result,long nowMillis) {
        if(result==null || nowMillis<=0L) return 0;
        int saved=0;
        for(VodMultiSourceSearchCoordinator.Movie movie:result.movies) {
            if(movie==null || movie.sources==null || movie.sources.isEmpty()) continue;
            TvBoxCmsApiAdapter.VodItem best=bestItem(movie.sources);
            if(best==null) continue;
            VodMultiSourceSearchCoordinator.SourceResult identitySource=firstValidSource(movie.sources);
            if(identitySource==null) continue;
            String catalogId=catalogId(movie,best,identitySource);
            VodCatalogItemEntity old=dao.getItem(catalogId);
            VodCatalogItemEntity canonical=new VodCatalogItemEntity(catalogId,
                    choose(best.name,movie.title),VodCatalogIdentityPolicy.normalizeTitle(movie.title),
                    movie.mediaType.name(),movie.releaseYear,choose(best.poster,old==null?"":old.poster),
                    choose(best.remarks,old==null?"":old.remarks),
                    choose(best.area,old==null?"":old.area),
                    choose(best.category,old==null?"":old.category),
                    choose(best.content,old==null?"":old.content),
                    old==null?nowMillis:old.firstSeenAtMillis,nowMillis);
            for(VodMultiSourceSearchCoordinator.SourceResult source:movie.sources) {
                if(source==null || source.item==null || source.sourceId==null
                        || source.sourceId.trim().isEmpty()) continue;
                TvBoxCmsApiAdapter.VodItem item=source.item;
                String sourceItemId=safe(item.id);
                if(sourceItemId.isEmpty()) continue;
                VodCatalogSourceItemEntity link=new VodCatalogSourceItemEntity(catalogId,
                        source.sourceId,sourceItemId,safe(item.name),nowMillis);
                ArrayList<VodPlaybackLineEntity> lines=new ArrayList<>();
                ArrayList<VodPlaybackEpisodeEntity> episodes=new ArrayList<>();
                appendPlayableLines(catalogId,source.sourceId,sourceItemId,
                        item.playLines,nowMillis,lines,episodes);
                dao.saveSourceSnapshot(canonical,link,lines,episodes);
                saved++;
            }
        }
        return saved;
    }

    public String catalogIdFor(String sourceId,String sourceItemId) {
        if(sourceId==null||sourceItemId==null)return "";
        String id=dao.findCatalogId(sourceId,sourceItemId);
        return id==null?"":id;
    }

    public VodCatalogItemEntity item(String catalogId) {
        if(catalogId==null||catalogId.trim().isEmpty())return null;
        return dao.getItem(catalogId);
    }

    public List<VodCatalogItemEntity> recent(int limit) {
        return Collections.unmodifiableList(dao.getRecent(Math.max(1,Math.min(500,limit))));
    }

    public List<VodCatalogSourceItemEntity> sources(String catalogId) {
        return Collections.unmodifiableList(dao.getSourceItems(catalogId));
    }

    public List<VodPlaybackLineEntity> lines(String catalogId) {
        return Collections.unmodifiableList(dao.getLines(catalogId));
    }

    public List<VodPlaybackLineEntity> linesForSourceItem(
            String catalogId,String sourceId,String sourceItemId) {
        ArrayList<VodPlaybackLineEntity> result=new ArrayList<>();
        for(VodPlaybackLineEntity line:dao.getLines(catalogId)) {
            if(sourceId.equals(line.sourceId)&&sourceItemId.equals(line.sourceItemId))
                result.add(line);
        }
        return Collections.unmodifiableList(result);
    }

    public List<VodPlaybackEpisodeEntity> episodes(String lineId) {
        return Collections.unmodifiableList(dao.getEpisodes(lineId));
    }

    /**
     * Enriches a search/list hit with its full CMS detail response. Search APIs
     * commonly omit play URLs; this updates only the selected provider's routes
     * and preserves previously saved routes when the detail response is sparse.
     */
    public int persistDetail(String catalogId,String sourceId,String sourceItemId,
            TvBoxCmsApiAdapter.VodItem detail,long nowMillis) {
        if(catalogId==null || sourceId==null || sourceItemId==null || detail==null
                || nowMillis<=0L || !sourceItemId.equals(safe(detail.id))) return 0;
        VodCatalogItemEntity item=dao.getItem(catalogId);
        if(item==null) return 0;
        VodCatalogSourceItemEntity sourceLink=null;
        for(VodCatalogSourceItemEntity candidate:dao.getSourceItems(catalogId)) {
            if(sourceId.equals(candidate.sourceId)
                    && sourceItemId.equals(candidate.sourceItemId)) {
                sourceLink=candidate;
                break;
            }
        }
        if(sourceLink==null) return 0;
        ArrayList<VodPlaybackLineEntity> lines=new ArrayList<>();
        ArrayList<VodPlaybackEpisodeEntity> episodes=new ArrayList<>();
        appendPlayableLines(catalogId,sourceId,sourceItemId,
                detail.playLines,nowMillis,lines,episodes);
        if(lines.isEmpty()) return 0;
        dao.saveSourceSnapshot(item,sourceLink,lines,episodes);
        return episodes.size();
    }

    private static void appendPlayableLines(String catalogId,String sourceId,
            String sourceItemId,List<TvBoxCmsApiAdapter.PlayLine> sourceLines,long nowMillis,
            ArrayList<VodPlaybackLineEntity> lines,
            ArrayList<VodPlaybackEpisodeEntity> episodes) {
        if(sourceLines==null)return;
        for(TvBoxCmsApiAdapter.PlayLine line:sourceLines) {
            if(line==null||line.episodes==null||line.episodes.isEmpty())continue;
            ArrayList<TvBoxCmsApiAdapter.Episode> validEpisodes=new ArrayList<>();
            for(TvBoxCmsApiAdapter.Episode episode:line.episodes) {
                if(episode!=null&&isSafePlaybackUrl(episode.url))validEpisodes.add(episode);
            }
            // Never persist an empty line: it would replace a previously useful route
            // set while giving the UI a selectable route with no playable episodes.
            if(validEpisodes.isEmpty())continue;
            int lineOrder=lines.size();
            String lineId=hash(catalogId+"|"+sourceId+"|"+sourceItemId+"|"
                    +safe(line.sourceName)+"|"+lineOrder);
            lines.add(new VodPlaybackLineEntity(lineId,catalogId,sourceId,
                    sourceItemId,safe(line.sourceName),lineOrder,nowMillis));
            int episodeOrder=0;
            for(TvBoxCmsApiAdapter.Episode episode:validEpisodes) {
                String episodeId=hash(lineId+"|"+episodeOrder+"|"+episode.url);
                episodes.add(new VodPlaybackEpisodeEntity(episodeId,lineId,
                        safe(episode.name),episode.url,episodeOrder++,nowMillis));
            }
        }
    }

    private static VodMultiSourceSearchCoordinator.SourceResult firstValidSource(
            List<VodMultiSourceSearchCoordinator.SourceResult> sources) {
        for(VodMultiSourceSearchCoordinator.SourceResult source:sources) {
            if(source!=null && source.item!=null && !safe(source.sourceId).isEmpty()
                    && !safe(source.item.id).isEmpty()) return source;
        }
        return null;
    }

    private static TvBoxCmsApiAdapter.VodItem bestItem(
            List<VodMultiSourceSearchCoordinator.SourceResult> sources) {
        TvBoxCmsApiAdapter.VodItem best=null;
        int bestScore=-1;
        for(VodMultiSourceSearchCoordinator.SourceResult source:sources) {
            if(source==null || source.item==null) continue;
            int candidateScore=score(source.item);
            if(candidateScore>bestScore) { best=source.item; bestScore=candidateScore; }
        }
        return best;
    }

    private static int score(TvBoxCmsApiAdapter.VodItem item) {
        if(item==null) return -1;
        return nonEmpty(item.poster)*8+nonEmpty(item.content)*5+nonEmpty(item.year)*3
                +nonEmpty(item.area)*2+nonEmpty(item.category)*2+nonEmpty(item.remarks)
                +(item.playLines==null?0:item.playLines.size()*2);
    }

    private static String catalogId(VodMultiSourceSearchCoordinator.Movie movie,
            TvBoxCmsApiAdapter.VodItem item,VodMultiSourceSearchCoordinator.SourceResult source) {
        String normalized=VodCatalogIdentityPolicy.normalizeTitle(movie.title);
        if(movie.releaseYear>0 && movie.mediaType!=VodCatalogIdentityPolicy.MediaType.UNKNOWN
                && !normalized.isEmpty()) {
            return hash(movie.mediaType.name()+"|"+normalized+"|"+movie.releaseYear);
        }
        return hash("provider|"+source.sourceId+"|"+safe(item.id));
    }

    private static boolean isSafePlaybackUrl(String value) {
        try {
            URI uri=URI.create(safe(value));
            String scheme=uri.getScheme();
            return uri.getHost()!=null && uri.getUserInfo()==null
                    && ("http".equalsIgnoreCase(scheme)||"https".equalsIgnoreCase(scheme));
        } catch(RuntimeException invalid) { return false; }
    }

    private static String hash(String value) {
        try {
            byte[] bytes=MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder out=new StringBuilder(64);
            for(byte b:bytes) out.append(String.format(Locale.ROOT,"%02x",b&0xff));
            return out.toString();
        } catch(Exception impossible) { throw new IllegalStateException(impossible); }
    }

    private static int nonEmpty(String value) { return safe(value).isEmpty()?0:1; }
    private static String choose(String preferred,String fallback) {
        String value=safe(preferred);
        return value.isEmpty()?safe(fallback):value;
    }
    private static String safe(String value) { return value==null?"":value.trim(); }
}
