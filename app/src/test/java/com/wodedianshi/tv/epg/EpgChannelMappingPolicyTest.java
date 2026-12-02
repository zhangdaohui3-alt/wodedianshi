package com.wodedianshi.tv.epg;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

public class EpgChannelMappingPolicyTest {
    @Test public void explicitXmltvIdWinsOverDisplayAlias() {
        EpgChannelMappingPolicy.ChannelDefinition a = new EpgChannelMappingPolicy.ChannelDefinition(
                "cctv-1", Collections.singletonList("xml-c1"), Arrays.asList("CCTV-1", "中央一套"));
        EpgChannelMappingPolicy.ChannelDefinition b = new EpgChannelMappingPolicy.ChannelDefinition(
                "cctv-2", Collections.singletonList("xml-c2"), Arrays.asList("CCTV-2", "中央二套"));
        Map<String,String> display = new HashMap<>();
        display.put("xml-c1", "中央二套");
        display.put("other", "CCTV-1");
        EpgChannelMappingPolicy.MappingResult result =
                EpgChannelMappingPolicy.resolve(Arrays.asList(a,b), null, display);
        assertEquals("cctv-1", result.mappings.get("xml-c1"));
        assertEquals("cctv-1", result.mappings.get("other"));
    }

    @Test public void ambiguousAliasIsNeverAutoMappedAndCanBeManuallyOverridden() {
        EpgChannelMappingPolicy.ChannelDefinition a = new EpgChannelMappingPolicy.ChannelDefinition(
                "channel-a", Collections.<String>emptyList(), Collections.singletonList("新闻频道"));
        EpgChannelMappingPolicy.ChannelDefinition b = new EpgChannelMappingPolicy.ChannelDefinition(
                "channel-b", Collections.<String>emptyList(), Collections.singletonList("新闻频道"));
        Map<String,String> display = Collections.singletonMap("xml-news", "新闻频道");
        EpgChannelMappingPolicy.MappingResult result =
                EpgChannelMappingPolicy.resolve(Arrays.asList(a,b), null, display);
        assertTrue(result.mappings.isEmpty());
        assertEquals(Collections.singletonList("xml-news"), result.ambiguousXmltvIds);

        result = EpgChannelMappingPolicy.resolve(Arrays.asList(a,b),
                Collections.singletonMap("xml-news", "channel-b"), display);
        assertEquals("channel-b", result.mappings.get("xml-news"));
        assertTrue(result.ambiguousXmltvIds.isEmpty());
    }

    @Test public void unmappedIdsAreReportedAndAliasNormalizationIsStable() {
        EpgChannelMappingPolicy.ChannelDefinition a = new EpgChannelMappingPolicy.ChannelDefinition(
                "cctv-5", Collections.<String>emptyList(), Arrays.asList("CCTV 5", "央视体育"));
        Map<String,String> display = new HashMap<>();
        display.put("xml-sport", "CCTV－5");
        display.put("unknown", "不存在的台");
        EpgChannelMappingPolicy.MappingResult result =
                EpgChannelMappingPolicy.resolve(Collections.singletonList(a), null, display);
        assertEquals("cctv-5", result.mappings.get("xml-sport"));
        assertEquals(Collections.singletonList("unknown"), result.unmappedXmltvIds);
        assertFalse(result.mappings.containsKey("unknown"));
    }
}
