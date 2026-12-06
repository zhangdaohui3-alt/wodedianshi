package com.wodedianshi.tv;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.util.List;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class VodM3uPlaylistClientTest {
    @Test public void parsesOnlyVODGroupsAndFileMedia(){
        String playlist="#EXTM3U\n"
                +"#EXTINF:-1 tvg-name=\"电影A\" group-title=\"电影\",电影A\n"
                +"https://media.example/a.m3u8\n"
                +"#EXTINF:-1 group-title=\"新闻\",新闻直播\n"
                +"https://media.example/live/index.m3u8\n"
                +"#EXTINF:-1,本地电影文件\n"
                +"https://media.example/movie.mp4\n";
        List<VodM3uPlaylistClient.Item> items=VodM3uPlaylistClient.parse(playlist);
        assertEquals(2,items.size());
        assertEquals("电影A",items.get(0).name);
        assertEquals("电影",items.get(0).category);
        assertEquals("https://media.example/a.m3u8",items.get(0).url);
        assertEquals("本地电影文件",items.get(1).name);
    }

    @Test public void rejectsUnsafeAndMalformedPlaylistEntries(){
        String playlist="#EXTM3U\n"
                +"#EXTINF:-1 group-title=\"电影\",危险地址\n"
                +"javascript:alert(1)\n"
                +"#EXTINF:-1 group-title=\"电影\",带账号地址\n"
                +"https://user:pass@media.example/a.m3u8\n";
        assertTrue(VodM3uPlaylistClient.parse(playlist).isEmpty());
        assertTrue(VodM3uPlaylistClient.parse("not a playlist").isEmpty());
    }

    @Test public void boundsPlaylistEntryCountAndSearchesNames(){
        StringBuilder playlist=new StringBuilder("#EXTM3U\n");
        for(int i=0;i<VodM3uPlaylistClient.MAX_ENTRIES+10;i++){
            playlist.append("#EXTINF:-1 group-title=\"电影\",影片").append(i).append("\n")
                    .append("https://media.example/").append(i).append(".m3u8\n");
        }
        List<VodM3uPlaylistClient.Item> items=VodM3uPlaylistClient.parse(playlist.toString());
        assertEquals(VodM3uPlaylistClient.MAX_ENTRIES,items.size());
        VodSourceDefinitionParser.Source source=VodSourceDefinitionParser.parseM3uUrl(
                "https://media.example/list.m3u","个人片单").sources.get(0);
        VodM3uPlaylistClient client=new VodM3uPlaylistClient(url->playlist.toString());
        try{
            List<VodM3uPlaylistClient.Item> found=client.search(source,"影片2999");
            assertEquals(1,found.size());
            assertEquals("影片2999",found.get(0).name);
        }catch(Exception error){fail(error.toString());}
    }

    @Test public void refusesCmsSourceAsPlaylist(){
        VodSourceDefinitionParser.Source source=VodSourceDefinitionParser.parseTvBoxConfig(
                "{\"sites\":[{\"key\":\"a\",\"name\":\"A\",\"api\":\"https://a.example/api\"}]}")
                .sources.get(0);
        try{
            new VodM3uPlaylistClient(url->"#EXTM3U").search(source,"电影");
            fail("CMS source must not be parsed as M3U");
        }catch(IllegalArgumentException expected){ }
        catch(Exception unexpected){fail(unexpected.toString());}
    }
}
