package com.wodedianshi.tv;

import java.util.HashMap;
import java.util.List;

/** Shared CatVod entrypoints implemented by the Java/JAR and QuickJS Spider engines. */
public interface VodSpiderRuntime extends AutoCloseable {
    String homeContent(boolean filter) throws Exception;
    String homeVideoContent() throws Exception;
    String categoryContent(String tid, String page, boolean filter, HashMap<String, String> extend) throws Exception;
    String detailContent(List<String> ids) throws Exception;
    String searchContent(String key, boolean quick, String page) throws Exception;
    String playerContent(String flag, String id, List<String> vipFlags) throws Exception;
    @Override void close();
}
