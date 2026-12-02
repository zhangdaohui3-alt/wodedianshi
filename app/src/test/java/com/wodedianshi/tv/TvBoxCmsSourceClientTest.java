package com.wodedianshi.tv;

import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28)
public class TvBoxCmsSourceClientTest {
    private VodSourceDefinitionParser.Source source() {
        return VodSourceDefinitionParser.parseTvBoxConfig(
                "{\"sites\":[{\"key\":\"demo\",\"name\":\"Demo\","
                + "\"api\":\"https://demo.example/api.php\"}]}")
                .sources.get(0);
    }

    @Test public void searchCallsTransportAndParsesReturnedCatalogue() throws Exception {
        final String[] requested={""};
        TvBoxCmsSourceClient client=new TvBoxCmsSourceClient(url -> {
            requested[0]=url;
            return "{\"list\":[{\"vod_id\":\"9\",\"vod_name\":\"测试电影\"}]}";
        });
        List<TvBoxCmsApiAdapter.VodItem> result=client.search(source(),"测试电影",1,20);
        assertTrue(requested[0].contains("ac=videolist"));
        assertTrue(requested[0].contains("wd=%E6%B5%8B%E8%AF%95%E7%94%B5%E5%BD%B1"));
        assertEquals("测试电影",result.get(0).name);
    }

    @Test public void listAndDetailUseTheirSpecificCmsActions() throws Exception {
        final String[] requested={""};
        TvBoxCmsSourceClient client=new TvBoxCmsSourceClient(url -> {
            requested[0]=url;
            return "{\"list\":[{\"vod_id\":\"1\",\"vod_name\":\"A\"}]}";
        });
        client.list(source(),3,30);
        assertTrue(requested[0].contains("ac=list&pg=3"));
        client.detail(source(),"1");
        assertTrue(requested[0].contains("ac=detail&pg=1"));
    }

    @Test public void malformedSourceKindIsRejectedBeforeTransport() throws Exception {
        VodSourceDefinitionParser.Source m3u=VodSourceDefinitionParser.parseM3uUrl(
                "https://a.example/list.m3u","M3U").sources.get(0);
        TvBoxCmsSourceClient client=new TvBoxCmsSourceClient(url -> {
            fail("transport must not be called");
            return "";
        });
        try { client.search(m3u,"film",1,20); fail(); }
        catch(IllegalArgumentException expected) {}
    }

    @Test public void transportFailureIsPropagatedForPerSourceIsolation() throws Exception {
        TvBoxCmsSourceClient client=new TvBoxCmsSourceClient(url -> {
            throw new java.io.IOException("simulated timeout");
        });
        try { client.search(source(),"film",1,20); fail(); }
        catch(java.io.IOException expected) {
            assertEquals("simulated timeout",expected.getMessage());
        }
    }
}
