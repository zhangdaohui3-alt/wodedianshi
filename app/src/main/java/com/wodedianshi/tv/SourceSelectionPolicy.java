package com.wodedianshi.tv;

import java.net.URI;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Deterministic, side-effect-free policy for selecting a live backup source. */
public final class SourceSelectionPolicy {
    private SourceSelectionPolicy() {}

    /** Positive modulo that works on every Android API level supported by the app. */
    public static int wrapIndex(int index, int size) {
        if (size <= 0) return -1;
        int wrapped = index % size;
        return wrapped < 0 ? wrapped + size : wrapped;
    }

    /**
     * Walks forward from the active source, skipping duplicate URLs, blocked entries
     * and preferring sources outside cooldown. If every distinct unblocked source is
     * cooling down, returns the first distinct unblocked source as a last-resort attempt.
     */
    public static int findNext(List<String> sources, int currentIndex,
                               Set<String> blocked, Set<String> coolingDown) {
        return findNextByEndpoint(sources,currentIndex,blocked,Collections.emptySet(),
                endpointKeys(coolingDown)::contains);
    }

    /** Check cooldown only for an eligible endpoint, stopping at the first healthy route. */
    static int findNextByEndpoint(List<String> sources,int currentIndex,Set<String> blocked,
            Set<String> failedEndpoints,java.util.function.Predicate<String> coolingDown) {
        if (sources == null || sources.size() < 2) return -1;
        int size = sources.size();
        int start = wrapIndex(currentIndex, size);
        return findEligible(sources,(start+1)%size,size-1,endpointKey(sources.get(start)),
                endpointKeys(blocked),failedEndpoints,coolingDown,null);
    }

    /** Prefer proven playback memory; otherwise start at the best ranked healthy route. */
    static int findInitialSource(List<String> ranked,String remembered,Set<String> blocked,
            java.util.function.Predicate<String> coolingDown) {
        if(ranked==null||ranked.isEmpty())return -1;
        Set<String> blockedKeys=endpointKeys(blocked);
        Set<String> cooled=null;
        if(hasSourceAddress(remembered)){
            String key=endpointKey(remembered);
            // A blocked remembered endpoint cannot win; skip its list lookup.
            if(!blockedKeys.contains(key)){
                int preferred=findEndpoint(ranked,key);
                if(preferred>=0){
                    if(!coolingDown.test(key))return preferred;
                    cooled=new HashSet<>();
                    cooled.add(key);
                }
            }
        }
        return findEligible(ranked,0,ranked.size(),null,blockedKeys,
                Collections.emptySet(),coolingDown,cooled);
    }

    private static int findEligible(List<String> sources,int start,int count,String activeKey,
            Set<String> blockedKeys,Set<String> failedEndpoints,
            java.util.function.Predicate<String> coolingDown,Set<String> cooled) {
        int fallback=-1;
        int size=sources.size();
        for(int step=0;step<count;step++){
            int index=(start+step)%size;
            String url = sources.get(index);
            if (!hasSourceAddress(url)) continue;
            String key = endpointKey(url);
            if (key.equals(activeKey) || blockedKeys.contains(key) || failedEndpoints.contains(key)) continue;
            if (fallback < 0) fallback = index;
            // One observation per distinct endpoint for this selection only.
            if(cooled!=null&&cooled.contains(key))continue;
            if(!coolingDown.test(key))return index;
            if(cooled==null)cooled=new HashSet<>();
            cooled.add(key);
        }
        return fallback;
    }

    private static Set<String> endpointKeys(Set<String> values) {
        if (values == null || values.isEmpty()) return Collections.emptySet();
        Set<String> keys = new HashSet<>();
        for (String value : values) keys.add(endpointKey(value));
        return keys;
    }

    /**
     * Compares endpoint identity without changing the URL sent to the player.
     * Scheme and DNS host are case-insensitive; default HTTP(S) ports are
     * equivalent. Path and query remain case-sensitive and byte-preserving.
     */
    public static String endpointKey(String value) {
        if (value == null) return "";
        String trimmed = value.trim();
        try {
            URI uri = new URI(trimmed);
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (scheme == null || host == null) return trimmed;
            scheme = scheme.toLowerCase(Locale.ROOT);
            host = host.toLowerCase(Locale.ROOT);
            int port = uri.getPort();
            if (("http".equals(scheme) && port == 80)
                    || ("https".equals(scheme) && port == 443)) port = -1;
            StringBuilder key = new StringBuilder(scheme).append("://");
            if (uri.getRawUserInfo() != null) {
                key.append(uri.getRawUserInfo()).append('@');
            }
            key.append(host);
            if (port >= 0) key.append(':').append(port);
            if (uri.getRawPath() != null) key.append(uri.getRawPath());
            if (uri.getRawQuery() != null) key.append('?').append(uri.getRawQuery());
            if (uri.getRawFragment() != null) key.append('#').append(uri.getRawFragment());
            return key.toString();
        } catch (Exception ignored) {
            return trimmed;
        }
    }

    /** Explicit user feedback concerns this station/endpoint association, not
     * the endpoint's transport quality or another station's use of the URL. */
    static String channelBlockKey(String identity,String url) {
        return blockKeyForPrefix(channelBlockPrefix(identity),url);
    }

    private static String channelBlockPrefix(String identity) {
        return identity==null||identity.isEmpty()?"":"station:"+StableKey.channelIdentity(identity)+":";
    }

    private static String blockKeyForPrefix(String prefix,String url) {
        if(prefix.isEmpty()||url==null||url.trim().isEmpty())return "";
        return prefix+StableKey.url(endpointKey(url));
    }

    static boolean isUserBlocked(Set<String> records,String identity,String url) {
        if(records==null||records.isEmpty()||url==null||url.isEmpty())return false;
        return matchesBlock(records,channelBlockPrefix(identity),url);
    }

    private static boolean matchesBlock(Set<String> records,String prefix,String url) {
        if(url==null||url.isEmpty())return false;
        // Preserve old explicit URL blocks without expanding them to other aliases.
        if(records.contains(url))return true;
        String key=blockKeyForPrefix(prefix,url);
        return !key.isEmpty()&&records.contains(key);
    }

    static Set<String> blockedUrls(Set<String> records,String identity,List<String> sources) {
        if(records==null||records.isEmpty()||sources==null||sources.isEmpty())return Collections.emptySet();
        String prefix=channelBlockPrefix(identity);
        Set<String> result=null;
        for(String url:sources){
            if(!matchesBlock(records,prefix,url))continue;
            if(result==null)result=new HashSet<>();
            result.add(url);
        }
        return result==null?Collections.emptySet():result;
    }

    /** Manual navigation uses exact user blocks, not automatic cooldown or alias exclusion. */
    static int findNextManualSource(List<String> sources,int from,int direction,
            Set<String> records,String identity) {
        if(sources==null||sources.size()<2)return -1;
        int size=sources.size(),start=wrapIndex(from,size);
        int delta=direction<0?-1:1;
        boolean hasBlocks=records!=null&&!records.isEmpty();
        String prefix=hasBlocks?channelBlockPrefix(identity):"";
        for(int step=1;step<size;step++){
            int index=wrapIndex(start+delta*step,size);
            String url=sources.get(index);
            if(hasSourceAddress(url)&&(!hasBlocks||!matchesBlock(records,prefix,url)))return index;
        }
        return -1;
    }

    static boolean hasSourceAddress(String url) {
        return url!=null&&!url.trim().isEmpty();
    }

    /** A stale menu must not modify another channel or silently select a changed URL. */
    public static int resolveManualSelection(Object menuChannel, Object selectedChannel,
            List<String> currentSources, String requestedUrl) {
        if (menuChannel == null || menuChannel != selectedChannel || currentSources == null
                || !hasSourceAddress(requestedUrl)) return -1;
        return currentSources.indexOf(requestedUrl);
    }

    /** A delayed manual request belongs to the same channel and playback
     * generation. Resolve by exact URL, never reuse a stale list position. */
    static int resolveQueuedManualSelection(Object expectedChannel,Object currentChannel,
            long expectedSerial,long currentSerial,List<String> sources,
            String expectedActive,String currentActive,String target,
            java.util.function.Predicate<String> isBlocked) {
        if(expectedSerial!=currentSerial||expectedActive==null
                ||!expectedActive.equals(currentActive)||expectedActive.equals(target))return -1;
        int index=resolveManualSelection(expectedChannel,currentChannel,sources,target);
        // Only a still-valid target needs a fresh user-block check.
        return index<0||isBlocked.test(target)?-1:index;
    }

    /** Finds a remembered URL in the current list without rewriting its signed path/query. */
    public static int findEquivalentSource(List<String> sources, String rememberedUrl) {
        if (sources == null || sources.isEmpty() || rememberedUrl == null || rememberedUrl.trim().isEmpty()) return -1;
        return findEndpoint(sources,endpointKey(rememberedUrl));
    }

    private static int findEndpoint(List<String> sources,String key) {
        for (int i = 0; i < sources.size(); i++) {
            if (key.equals(endpointKey(sources.get(i)))) return i;
        }
        return -1;
    }

    /**
     * Resumes a rotating scan after the last URL identity rather than relying only
     * on a list index. This keeps progress stable when a playlist inserts or removes
     * entries between scheduled runs.
     */
    public static int nextScanStart(List<String> urls, String lastScannedKey, int fallbackIndex) {
        return urls == null ? -1 : nextScanStart(urls.size(), urls::get, lastScannedKey, fallbackIndex);
    }

    /** Reverse search preserves the last-occurrence rule and avoids hashing
     * earlier entries once the exact persisted cursor has been located. */
    static int nextScanStart(int size, java.util.function.IntFunction<String> urlAt,
                             String lastScannedKey, int fallbackIndex) {
        if (size <= 0) return -1;
        if (lastScannedKey != null && !lastScannedKey.isEmpty()) {
            for (int i = size - 1; i >= 0; i--) {
                if (StableKey.url(urlAt.apply(i)).equals(lastScannedKey)) return (i + 1) % size;
            }
        }
        return wrapIndex(fallbackIndex, size);
    }

    /** Returns the stable key of the last item consumed by a scan window. */
    public static String lastScannedKey(List<String> urls, int startIndex, int scannedCount) {
        return urls == null ? "" : lastScannedKey(urls.size(), urls::get, startIndex, scannedCount);
    }

    static String lastScannedKey(int size, java.util.function.IntFunction<String> urlAt,
                                 int startIndex, int scannedCount) {
        if (size <= 0 || scannedCount <= 0) return "";
        int start = wrapIndex(startIndex, size);
        int last = (int)(((long)start + scannedCount - 1) % size);
        return StableKey.url(urlAt.apply(last));
    }
}
