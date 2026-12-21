package com.wodedianshi.tv;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class VodSpiderWebResolverTest {
    @Test public void usesTvBoxHostRegexAndExcludeRulesBeforeDefaultSniffer() {
        VodSpiderSiteConfig.SniffRule rule=new VodSpiderSiteConfig.SniffRule(
                "demo",Collections.singletonList("video.example"),
                Collections.singletonList("/stream/.*\\.m3u8"),
                Collections.singletonList("/ads/"),
                Collections.emptyList());
        List<VodSpiderSiteConfig.SniffRule> rules=Collections.singletonList(rule);
        assertTrue(VodSpiderWebResolver.isMediaRequest(
                "https://video.example/stream/movie.m3u8",rules,null));
        assertFalse(VodSpiderWebResolver.isMediaRequest(
                "https://video.example/ads/ad.m3u8",rules,null));
        assertFalse(VodSpiderWebResolver.isMediaRequest(
                "https://other.example/page.html",rules,null));
        assertTrue(VodSpiderWebResolver.isMediaRequest(
                "https://other.example/video.mp4?token=1",rules,null));
    }

    @Test public void runsClickScriptBeforeConfiguredRuleScripts() {
        VodSpiderSiteConfig.SniffRule rule=new VodSpiderSiteConfig.SniffRule(
                "demo",Collections.singletonList("video.example"),
                Collections.emptyList(),Collections.emptyList(),
                Arrays.asList("window.ruleOne();","window.ruleTwo();"));
        List<String> scripts=VodSpiderWebResolver.sniffScripts(
                "https://video.example/watch",Collections.singletonList(rule),
                "window.clickPlay();");
        assertEquals(Arrays.asList("window.clickPlay();","window.ruleOne();","window.ruleTwo();"),scripts);
    }

    @Test public void doesNotDuplicateClickScriptAlreadyInRule() {
        VodSpiderSiteConfig.SniffRule rule=new VodSpiderSiteConfig.SniffRule(
                "demo",Collections.singletonList("video.example"),
                Collections.emptyList(),Collections.emptyList(),
                Arrays.asList("window.clickPlay();","window.ruleOne();"));
        List<String> scripts=VodSpiderWebResolver.sniffScripts(
                "https://video.example/watch",Collections.singletonList(rule),
                "window.clickPlay();");
        assertEquals(Arrays.asList("window.clickPlay();","window.ruleOne();"),scripts);
    }

    @Test public void preservesPageCookiesAndAuthorizationWhileOverridingInterceptedHeaders() {
        java.util.Map<String,String> page=new java.util.LinkedHashMap<>();
        page.put("Cookie","sid=page");
        page.put("Authorization","Bearer token");
        page.put("Referer","https://source.example/watch");
        page.put("User-Agent","Page-UA");
        java.util.Map<String,String> intercepted=new java.util.LinkedHashMap<>();
        intercepted.put("user-agent","Media-UA");
        intercepted.put("Range","bytes=0-");
        intercepted.put("Referer","https://cdn.example/");
        java.util.Map<String,String> result=VodSpiderWebResolver.hitHeaders(
                intercepted,page,"https://source.example/watch");
        assertEquals("sid=page",result.get("Cookie"));
        assertEquals("Bearer token",result.get("Authorization"));
        assertEquals("Media-UA",result.get("user-agent"));
        assertEquals("https://cdn.example/",result.get("Referer"));
        assertFalse(result.containsKey("Range"));
    }

}
