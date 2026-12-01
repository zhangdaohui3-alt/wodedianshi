package com.wodedianshi.tv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Provider-neutral EPG normalization. Programme times are UTC epoch milliseconds. */
public final class EpgProgrammePolicy {
    private EpgProgrammePolicy() {}

    public static final class Programme {
        public final String channelId, title, description;
        /** Legacy unscoped value; never use this to resolve a specific provider. */
        @Deprecated public final String providerProgrammeId;
        public final long startMillis, endMillis;
        /** Provider-specific source IDs. Keys are stable provider IDs. */
        public final Map<String, String> providerProgrammeIds;
        private final Set<String> conflictingProviderIds;

        /** Legacy constructor retained for source compatibility; its ID is intentionally unscoped. */
        public Programme(String channelId, String title, long startMillis, long endMillis,
                         String description, String providerProgrammeId) {
            this(channelId,title,startMillis,endMillis,description,
                    Collections.<String,String>emptyMap(),Collections.<String>emptySet(),
                    clean(providerProgrammeId));
        }

        public Programme(String channelId, String title, long startMillis, long endMillis,
                         String description, String providerId, String providerProgrammeId) {
            this(channelId,title,startMillis,endMillis,description,
                    singletonProviderId(providerId,providerProgrammeId),
                    Collections.<String>emptySet(),"");
        }

        private Programme(String channelId,String title,long startMillis,long endMillis,String description,
                          Map<String,String> ids,Set<String> conflicts,String legacyId) {
            this.channelId=channelId;this.title=title;this.startMillis=startMillis;this.endMillis=endMillis;
            this.description=description;
            this.providerProgrammeIds=Collections.unmodifiableMap(new LinkedHashMap<String,String>(ids));
            this.conflictingProviderIds=Collections.unmodifiableSet(new LinkedHashSet<String>(conflicts));
            this.providerProgrammeId=legacyId;
        }
        public long durationMillis(){return endMillis-startMillis;}
        public String providerProgrammeIdFor(String providerId){
            String id=providerProgrammeIds.get(clean(providerId));
            return id==null||conflictingProviderIds.contains(clean(providerId))?"":id;
        }
        private static Map<String,String> singletonProviderId(String provider,String programme){
            Map<String,String> ids=new LinkedHashMap<String,String>();
            String p=clean(provider),id=clean(programme);
            if(!p.isEmpty()&&!id.isEmpty())ids.put(p,id);
            return ids;
        }
    }

    public static List<Programme> normalizeAndMerge(List<Programme> input) {
        if(input==null||input.isEmpty())return Collections.emptyList();
        Map<Identity,Programme> merged=new LinkedHashMap<Identity,Programme>();
        for(Programme raw:input){
            Programme p=normalize(raw);if(p==null)continue;
            Identity key=new Identity(p);Programme old=merged.get(key);
            merged.put(key,old==null?p:merge(old,p));
        }
        List<Programme> out=new ArrayList<Programme>(merged.values());
        Collections.sort(out,new Comparator<Programme>(){
            @Override public int compare(Programme a,Programme b){
                int c=Long.compare(a.startMillis,b.startMillis);if(c!=0)return c;
                c=a.channelId.compareTo(b.channelId);return c!=0?c:a.title.compareToIgnoreCase(b.title);
            }
        });
        return Collections.unmodifiableList(out);
    }

    private static Programme normalize(Programme p){
        if(p==null||p.channelId==null||p.title==null)return null;
        String channel=p.channelId.trim(),title=clean(p.title);
        if(channel.isEmpty()||title.isEmpty()||p.startMillis<=0L||p.endMillis<=p.startMillis)return null;
        Map<String,String> ids=new LinkedHashMap<String,String>();
        for(Map.Entry<String,String> e:p.providerProgrammeIds.entrySet()){
            String provider=clean(e.getKey()),id=clean(e.getValue());
            if(!provider.isEmpty()&&!id.isEmpty())ids.put(provider,id);
        }
        return new Programme(channel,title,p.startMillis,p.endMillis,clean(p.description),
                ids,p.conflictingProviderIds,p.providerProgrammeId);
    }

    private static Programme merge(Programme a,Programme b){
        Map<String,String> ids=new LinkedHashMap<String,String>(a.providerProgrammeIds);
        Set<String> conflicts=new LinkedHashSet<String>(a.conflictingProviderIds);
        conflicts.addAll(b.conflictingProviderIds);
        for(Map.Entry<String,String> e:b.providerProgrammeIds.entrySet()){
            String provider=e.getKey(),incoming=e.getValue(),existing=ids.get(provider);
            if(conflicts.contains(provider))continue;
            if(existing==null)ids.put(provider,incoming);
            else if(!existing.equals(incoming)){ids.remove(provider);conflicts.add(provider);}
        }
        String legacy=ids.size()==1?ids.values().iterator().next():"";
        return new Programme(a.channelId,better(a.title,b.title),a.startMillis,Math.max(a.endMillis,b.endMillis),
                better(a.description,b.description),ids,conflicts,legacy);
    }

    private static String better(String a,String b){
        if(a==null||a.isEmpty())return b==null?"":b;if(b==null||b.isEmpty())return a;
        if(b.length()!=a.length())return b.length()>a.length()?b:a;
        return a.compareTo(b)<=0?a:b;
    }
    private static String clean(String s){
        if(s==null)return "";
        StringBuilder out=new StringBuilder(s.length());boolean space=false;
        for(int i=0;i<s.length();i++){
            char c=s.charAt(i);if(c=='\u200B'||c=='\uFEFF'||c=='\u2060')continue;
            if(Character.isWhitespace(c)||Character.isSpaceChar(c))space=out.length()>0;
            else{if(space)out.append(' ');out.append(c);space=false;}
        }
        return out.toString().trim();
    }
    private static final class Identity{
        final String channel,title;final long start;
        Identity(Programme p){channel=p.channelId;title=p.title.toLowerCase(java.util.Locale.ROOT);start=p.startMillis;}
        @Override public boolean equals(Object o){
            if(this==o)return true;if(!(o instanceof Identity))return false;
            Identity x=(Identity)o;return start==x.start&&channel.equals(x.channel)&&title.equals(x.title);
        }
        @Override public int hashCode(){
            int h=channel.hashCode();h=31*h+title.hashCode();return 31*h+(int)(start^(start>>>32));
        }
    }
}
