package com.wodedianshi.tv;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;

public class VodSpiderRelativeJarImportTest {
    @Test public void resolvesInheritedRelativeJarAgainstRemoteConfigLocation() {
        String config = "{\"spider\":\"./jar/catvod.jar;md5;0123456789abcdef0123456789abcdef\","
                + "\"sites\":[{\"key\":\"csp_demo\",\"name\":\"演示\","
                + "\"type\":3,\"api\":\"csp_Demo\"}]}";
        List<VodSpiderSiteConfig> sites = VodSourceImportParser.parseSpiderSites(config,
                "https://raw.githubusercontent.com/example/repo/main/config.json");
        assertEquals(1, sites.size());
        assertEquals("https://raw.githubusercontent.com/example/repo/main/jar/catvod.jar"
                + ";md5;0123456789abcdef0123456789abcdef", sites.get(0).jar);
    }
}
