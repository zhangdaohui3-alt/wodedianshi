package com.wodedianshi.tv;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Bounded, data-only M3U VOD importer. It never executes playlist directives.
 * Only entries explicitly grouped as VOD/movie/series or with a file-like
 * media URL are exposed to the on-demand catalogue; ordinary live channels
 * are not silently mixed into movie search.
 */
public final class VodM3uPlaylistClient {
    public static final int CONNECT_TIMEOUT_MS=4000;
    public static final int READ_TIMEOUT_MS=5500;
    public static final int MAX_PLAYLIST_BYTES=8*1024*1024;
    public static final int MAX_ENTRIES=3000;
    private static final Pattern ATTRIBUTE=Pattern.compile("([A-Za-z0-9_-]+)=\"([^\"]*)\"");

    public interface Transport { String get(String address) throws Exception; }

    public static final class Item {
        public final String id,name,category,poster,url;
        Item(String id,String name,String category,String poster,String url) {
            this.id=id;this.name=name;this.category=category;this.poster=poster;this.url=url;
        }
    }

    private final Transport transport;
    public VodM3uPlaylistClient(){this(VodM3uPlaylistClient::httpGet);}
    public VodM3uPlaylistClient(Transport transport){
        if(transport==null)throw new IllegalArgumentException("transport is required");
        this.transport=transport;
    }

    public List<Item> search(VodSourceDefinitionParser.Source source,String keyword)throws Exception{
        if(source==null||source.kind!=VodSourceDefinitionParser.Kind.M3U_PLAYLIST)
            throw new IllegalArgumentException("来源不是 M3U 播放列表");
        checkCancelled();
        String raw=transport.get(source.endpoint);
        List<Item> all=parse(raw);
        String query=keyword==null?"":keyword.trim().toLowerCase(Locale.ROOT);
        if(query.isEmpty())return all;
        ArrayList<Item> matches=new ArrayList<>();
        for(Item item:all){
            checkCancelled();
            if(item.name.toLowerCase(Locale.ROOT).contains(query)
                    ||item.category.toLowerCase(Locale.ROOT).contains(query))
                matches.add(item);
            if(matches.size()>=500)break;
        }
        return Collections.unmodifiableList(matches);
    }

    public static List<Item> parse(String raw){
        if(raw==null||raw.trim().isEmpty()||raw.length()>MAX_PLAYLIST_BYTES)
            return Collections.emptyList();
        String[] lines=raw.replace("\r","").split("\n");
        if(lines.length==0||!lines[0].trim().startsWith("#EXTM3U"))
            return Collections.emptyList();
        ArrayList<Item> result=new ArrayList<>();
        String pendingName="",pendingGroup="",pendingLogo="";
        for(String line:lines){
            String value=line.trim();
            if(value.isEmpty())continue;
            if(value.regionMatches(true,0,"#EXTINF:",0,8)){
                int comma=findTitleComma(value);
                if(comma<0){pendingName="";pendingGroup="";pendingLogo="";continue;}
                String metadata=value.substring(8,comma);
                String title=value.substring(comma+1).trim();
                pendingName=title;
                pendingGroup=attribute(metadata,"group-title");
                pendingLogo=attribute(metadata,"tvg-logo");
                String tvgName=attribute(metadata,"tvg-name");
                if(pendingName.isEmpty())pendingName=tvgName;
                continue;
            }
            if(value.startsWith("#"))continue;
            if(pendingName.isEmpty()||!safeHttpUrl(value)||!isVodCandidate(value,pendingGroup)){
                pendingName="";pendingGroup="";pendingLogo="";
                continue;
            }
            String id="m3uitem-"+sha256(value);
            result.add(new Item(id,bound(pendingName,180),bound(pendingGroup,100),
                    safeHttpUrl(pendingLogo)?pendingLogo:"",value));
            pendingName="";pendingGroup="";pendingLogo="";
            if(result.size()>=MAX_ENTRIES)break;
        }
        return Collections.unmodifiableList(result);
    }

    private static boolean isVodCandidate(String url,String group){
        String g=group==null?"":group.toLowerCase(Locale.ROOT);
        if(g.contains("电影")||g.contains("电视剧")||g.contains("剧集")
                ||g.contains("纪录")||g.contains("动画")||g.contains("综艺")
                ||g.contains("movie")||g.contains("film")||g.contains("series")
                ||g.contains("vod")||g.contains("documentary"))return true;
        try{
            String path=URI.create(url).getPath();
            if(path==null)return false;
            String p=path.toLowerCase(Locale.ROOT);
            return p.endsWith(".mp4")||p.endsWith(".mkv")||p.endsWith(".mov")
                    ||p.endsWith(".avi")||p.endsWith(".flv")||p.endsWith(".wmv");
        }catch(RuntimeException invalid){return false;}
    }

    private static int findTitleComma(String value){
        boolean quoted=false;
        for(int i=8;i<value.length();i++){
            char ch=value.charAt(i);
            if(ch=='"')quoted=!quoted;
            else if(ch==','&&!quoted)return i;
        }
        return -1;
    }

    private static String attribute(String metadata,String name){
        Matcher matcher=ATTRIBUTE.matcher(metadata);
        while(matcher.find())if(name.equalsIgnoreCase(matcher.group(1)))
            return matcher.group(2).trim();
        return "";
    }

    private static boolean safeHttpUrl(String value){
        if(value==null||value.trim().isEmpty()||value.length()>4096)return false;
        try{
            URI uri=URI.create(value.trim());
            String scheme=uri.getScheme();
            return scheme!=null&&("http".equalsIgnoreCase(scheme)||"https".equalsIgnoreCase(scheme))
                    &&uri.getHost()!=null&&uri.getUserInfo()==null;
        }catch(RuntimeException invalid){return false;}
    }

    private static String httpGet(String address)throws Exception{
        String current=address;
        for(int redirects=0;redirects<=3;redirects++){
            checkCancelled();
            if(!safeHttpUrl(current))throw new java.io.IOException("M3U URL must use HTTP/HTTPS");
            HttpURLConnection connection=(HttpURLConnection)new URL(current).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept","audio/x-mpegurl, application/vnd.apple.mpegurl, text/plain, */*");
            connection.setRequestProperty("User-Agent","MyTV-Android/4.x (M3U VOD catalogue)");
            try{
                int status=connection.getResponseCode();
                if(status==301||status==302||status==303||status==307||status==308){
                    String location=connection.getHeaderField("Location");
                    if(location==null||redirects==3)throw new java.io.IOException("M3U redirect limit reached");
                    current=URI.create(current).resolve(location).toString();
                    if(!safeHttpUrl(current))throw new java.io.IOException("Unsafe M3U redirect");
                    continue;
                }
                if(status==429)throw new java.io.IOException("M3U source rate limited (HTTP 429)");
                if(status<200||status>=300)throw new java.io.IOException("M3U source HTTP "+status);
                try(InputStream input=connection.getInputStream();
                    ByteArrayOutputStream output=new ByteArrayOutputStream()){
                    byte[] buffer=new byte[8192];int count;
                    while((count=input.read(buffer))!=-1){
                        checkCancelled();
                        if(output.size()+count>MAX_PLAYLIST_BYTES)
                            throw new java.io.IOException("M3U playlist exceeded size limit");
                        output.write(buffer,0,count);
                    }
                    return new String(output.toByteArray(),StandardCharsets.UTF_8);
                }
            }finally{connection.disconnect();}
        }
        throw new java.io.IOException("M3U redirect limit reached");
    }

    private static void checkCancelled()throws java.io.InterruptedIOException{
        if(Thread.currentThread().isInterrupted())
            throw new java.io.InterruptedIOException("M3U request cancelled");
    }

    private static String bound(String value,int max){
        String clean=value==null?"":value.trim();
        return clean.length()>max?clean.substring(0,max):clean;
    }

    private static String sha256(String value){
        try{
            byte[] bytes=MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder out=new StringBuilder(bytes.length*2);
            for(byte b:bytes)out.append(String.format(Locale.ROOT,"%02x",b&0xff));
            return out.toString();
        }catch(Exception impossible){throw new IllegalStateException(impossible);}
    }
}
