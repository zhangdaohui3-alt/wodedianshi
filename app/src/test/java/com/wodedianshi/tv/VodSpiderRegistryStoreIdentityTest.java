package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodSpiderRegistryStoreIdentityTest {
    @Test public void jarIsPartOfSpiderRepositoryIdentity() {
        String first=VodSpiderRegistryStore.identity("csp_demo","csp_Demo","https://a.test/spider.jar");
        String second=VodSpiderRegistryStore.identity("csp_demo","csp_Demo","https://b.test/spider.jar");
        assertNotEquals(first,second);
        assertEquals(first,VodSpiderRegistryStore.identity("csp_demo","csp_Demo","https://a.test/spider.jar"));
    }
}
