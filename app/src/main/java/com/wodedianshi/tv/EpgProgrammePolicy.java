package com.wodedianshi.tv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Provider-neutral normalization for EPG programme rows. Times are UTC epoch milliseconds. */
public final class EpgProgrammePolicy {
    private EpgProgrammePolicy() {}
    public static final class Programme {
        public final String channelId, title, description, providerProgrammeId;
        public final long startMillis, endMillis;
        public Programme(String channelId, String title, long startMillis, long endMillis,
                         String description, String providerProgrammeId) {
            this.channelId=channelId; this.title=title; this.startMillis=startMillis; this.endMillis=endMillis;
            this.description=description; this.providerProgrammeId=providerProgrammeId;
        }
        public long durationMillis() { return endMillis-startMillis; }
    }
    public static List<Programme> normalizeAndMerge(List<Programme> input) {
        if(input==null||input.isEmpty()) return Collections.emptyList();
        Map<Identity,Programme> merged=new LinkedHashMap<Identity,Programme>();
        for(Programme raw:input){
            Programme p=normalize(raw); if(p==null) continue;
            Identity key=new Identity(p); Programme old=merged.get(key);
            merged.put(key,old==null?p:merge(old,p));
        }
        List<Programme> out=new ArrayList<Programme>(merged.values());
        Collections.sort(out,new Comparator<Programme>() {
            @Override public int compare(Programme a,Programme b){
                int c=Long.compare(a.startMillis,b.startMillis); if(c!=0)return c;
                c=a.channelId.compareTo(b.channelId); return c!=0?c:a.title.compareToIgnoreCase(b.title);
            }
        });
        return Collections.unmodifiableList(out);
    }
    private static Programme normalize(Programme p){
        if(p==null||p.channelId==null||p.title==null)return null;
        String channel=p.channelId.trim(),title=clean(p.title);
        if(channel.isEmpty()||title.isEmpty()||p.startMillis<=0L||p.endMillis<=p.startMillis)return null;
        return new Programme(channel,title,p.startMillis,p.endMillis,clean(p.description),clean(p.providerProgrammeId));
    }
    private static Programme merge(Programme a,Programme b){
        return new Programme(a.channelId,better(a.title,b.title),a.startMillis,Math.max(a.endMillis,b.endMillis),
                better(a.description,b.description),mergeProviderId(a.providerProgrammeId,b.providerProgrammeId));
    }
    private static String mergeProviderId(String a,String b){\n        if(a==null||a.isEmpty())return b==null?"":b;\n        if(b==null||b.isEmpty())return a;\n        return a.equals(b)?a:"";\n    }\n    private static String better(String a,String b){
        if(a==null||a.isEmpty())return b==null?"":b;if(b==null||b.isEmpty())return a;
        if(b.length()!=a.length())return b.length()>a.length()?b:a;return a.compareTo(b)<=0?a:b;
    }
    private static String clean(String s){
        if(s==null)return "";StringBuilder out=new StringBuilder(s.length());boolean space=false;
        for(int i=0;i<s.length();i++){char c=s.charAt(i);if(c=='\u200B'||c=='\uFEFF'||c=='\u2060')continue;
            if(Character.isWhitespace(c)||Character.isSpaceChar(c)){space=out.length()>0;}else{if(space)out.append(' ');out.append(c);space=false;}}
        return out.toString().trim();
    }
    private static final class Identity{
        final String channel,title;final long start;
        Identity(Programme p){channel=p.channelId;title=p.title.toLowerCase(java.util.Locale.ROOT);start=p.startMillis;}
        @Override public boolean equals(Object o){if(this==o)return true;if(!(o instanceof Identity))return false;Identity x=(Identity)o;return start==x.start&&channel.equals(x.channel)&&title.equals(x.title);}
        @Override public int hashCode(){int h=channel.hashCode();h=31*h+title.hashCode();return 31*h+(int)(start^(start>>>32));}
    }
}
