package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class ChannelIdentityPolicyTest {
    @Test public void recognizedCctvAndSatelliteKeepTheirCanonicalKeys() {
        assertEquals("CCTV-1|cctv", ChannelIdentityPolicy.identity("CCTV-1", "CCTV1", "fallback"));
        assertEquals("湖南卫视|satellite", ChannelIdentityPolicy.identity("湖南卫视", "HunanTV", "fallback"));
    }

    @Test public void cetvOneAndThreeHaveStableCrossFeedIdentities() {
        assertEquals("CETV-1|cetv", ChannelIdentityPolicy.identity("CETV-1", "provider.a.cetv1", "host:a"));
        assertEquals("CETV-1|cetv", ChannelIdentityPolicy.identity("CETV1 高清", "provider.b.cetv1", "host:b"));
        assertEquals("CETV-1|cetv", ChannelIdentityPolicy.identity("中国教育电视台一套", "provider.c", "host:c"));
        assertEquals("CETV-3|cetv", ChannelIdentityPolicy.identity("CETV-3", "provider.a.cetv3", "host:a"));
        assertEquals("CETV-3|cetv", ChannelIdentityPolicy.identity("中国教育电视台第3套", "provider.b", "host:b"));
        assertNotEquals(ChannelIdentityPolicy.identity("CETV-1", "", "host:a"),
                ChannelIdentityPolicy.identity("CETV-3", "", "host:b"));
        assertEquals("", ChannelIdentityPolicy.broadcasterIdentity("CETV-2"));
        assertEquals("CETV-1|cetv", ChannelIdentityPolicy.identity("", "provider.x", "cetv-1|教育|host:a"));
        assertEquals("CETV-3|cetv", ChannelIdentityPolicy.identity("", "provider.y", "cetv-3|教育|host:b"));
        assertEquals("CETV-1|cetv", SourceDiscoveryIdentityPolicy.identity(
                "CETV-1", "教育", "https://feed-a.example/cetv1.m3u8", "provider.a", ""));
        assertEquals("CETV-1|cetv", SourceDiscoveryIdentityPolicy.identity(
                "CETV1 高清", "教育", "https://feed-b.example/cetv1.m3u8", "provider.b", ""));
        assertEquals("CETV-3|cetv", SourceDiscoveryIdentityPolicy.identity(
                "中国教育电视台三套", "教育", "https://feed-c.example/cetv3.m3u8", "provider.c", ""));
    }

    @Test public void discoveryBroadcasterKeysIgnoreLowerPriorityIdentityEvidence() {
        assertEquals("CCTV-1|cctv", SourceDiscoveryIdentityPolicy.identity(
                "CCTV-1", "地方", "not a valid URI", "provider.local", ""));
        assertEquals("湖南卫视|satellite", SourceDiscoveryIdentityPolicy.identity(
                "湖南卫视", "地方", "https://other.example/live", "provider.local", ""));
        assertEquals("local:广东|深圳|深圳都市频道", SourceDiscoveryIdentityPolicy.identity(
                "深圳都市频道", "地方", "https://a.example/live", "provider.local", ""));
        assertEquals("tvgid:provider.unique", SourceDiscoveryIdentityPolicy.identity(
                "测试频道", "地方", "https://a.example/live", "provider.unique", ""));
        assertEquals("测试频道|地方|host:a.example", SourceDiscoveryIdentityPolicy.identity(
                "测试频道", "地方", "https://a.example/live", "", ""));
    }

    @Test public void stableTvgIdGroupsSameLocalChannelAcrossDifferentHosts() {
        String first = ChannelIdentityPolicy.identity("", "FJTV.FUZHOU", "福建综合|地方|host:a.example");
        String second = ChannelIdentityPolicy.identity("", " fjtv.fuzhou ", "福建综合|地方|host:b.example");
        assertEquals("tvgid:fjtv.fuzhou", first);
        assertEquals(first, second);
    }

    @Test public void differentTvgIdsDoNotMergeSameNamedChannels() {
        String first = ChannelIdentityPolicy.identity("", "FJTV.FUZHOU", "福建综合|地方|host:a.example");
        String second = ChannelIdentityPolicy.identity("", "FJTV.XIAMEN", "福建综合|地方|host:b.example");
        assertNotEquals(first, second);
    }

    @Test public void weakOrMissingTvgIdsKeepHostScopedFallback() {
        assertEquals("福建综合|地方|host:a.example",
                ChannelIdentityPolicy.identity("", "101", "福建综合|地方|host:a.example"));
        assertEquals("福建综合|地方|host:b.example",
                ChannelIdentityPolicy.identity("", "", "福建综合|地方|host:b.example"));
    }

    @Test public void mergesSameRecognizedCityStationAcrossHostsAndProviderIds() {
        String local = ChannelIdentityPolicy.localStationIdentity("深圳都市频道", "");
        String first = ChannelIdentityPolicy.identity("", "PROVIDER_A_SHENZHEN", "host:a", local);
        String second = ChannelIdentityPolicy.identity("", "PROVIDER_B_SHENZHEN", "host:b",
                ChannelIdentityPolicy.localStationIdentity("深圳都市频道 高清", ""));
        assertEquals("local:广东|深圳|深圳都市频道", local);
        assertEquals(first, second);
    }

    @Test public void activityIdentityMatchesSourceDiscoveryForLocalStations() {
        String activityA = ChannelIdentityPolicy.activityIdentity(
                "", "provider.a.shenzhen", "深圳都市频道|地方|host:a", "深圳都市频道", "");
        String activityB = ChannelIdentityPolicy.activityIdentity(
                "", "provider.b.shenzhen", "深圳都市频道|地方|host:b", "深圳都市频道 高清", "");
        String discovery = SourceDiscoveryIdentityPolicy.identity(
                "深圳都市频道", "地方", "https://feed-c.example/live", "provider.c.shenzhen", "");
        assertEquals("local:广东|深圳|深圳都市频道", activityA);
        assertEquals(activityA, activityB);
        assertEquals(activityA, discovery);
    }

    @Test public void bilingualMetadataKeepsOneCityAndRejectsMultipleCities() {
        assertEquals("local:广东|深圳|深圳都市频道",
                ChannelIdentityPolicy.localStationIdentity("深圳都市频道", "Shenzhen City Channel"));
        assertEquals("", ChannelIdentityPolicy.localStationIdentity("深圳广州新闻频道", ""));
    }

    @Test public void prefersChineseGuideLabelForEnglishDisplayName() {
        assertEquals("local:广东|深圳|深圳都市频道",
                ChannelIdentityPolicy.localStationIdentity(
                        "Shenzhen City Channel", "深圳都市频道"));
    }

    @Test public void recognizesMunicipalitiesAsTheirOwnCityIdentity() {
        assertEquals("local:北京|北京|北京新闻频道",
                ChannelIdentityPolicy.localStationIdentity("北京新闻频道", ""));
        assertEquals("local:上海|上海|上海纪实频道",
                ChannelIdentityPolicy.localStationIdentity("上海纪实频道", ""));
    }

    @Test public void localStationMergeRequiresAnUnambiguousCityAndSpecificLabel() {
        assertEquals("", ChannelIdentityPolicy.localStationIdentity("福州综合频道", ""));
        assertEquals("", ChannelIdentityPolicy.localStationIdentity("福建新闻综合", ""));
        assertEquals("local:福建|福州|福建福州综合频道",
                ChannelIdentityPolicy.localStationIdentity("福建福州综合频道", ""));
        assertNotEquals(
                ChannelIdentityPolicy.localStationIdentity("深圳新闻频道", ""),
                ChannelIdentityPolicy.localStationIdentity("广州新闻频道", ""));
    }

    @Test public void keepsProviderNamespacePunctuation() {
        assertEquals("fjtv.fuzhou", ChannelIdentityPolicy.normalizeTvgId(" FJTV.FUZHOU "));
        assertEquals("", ChannelIdentityPolicy.normalizeTvgId("123"));
        assertEquals("", ChannelIdentityPolicy.normalizeTvgId("abc"));
    }
}
