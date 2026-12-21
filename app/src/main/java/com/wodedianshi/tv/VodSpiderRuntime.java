package com.wodedianshi.tv;

import java.util.Map;
import java.util.List;

/** Shared CatVod entrypoints implemented by the Java/JAR and QuickJS Spider engines. */
public interface VodSpiderRuntime extends AutoCloseable {
    String homeContent(boolean filter) throws Exception;
    String homeVideoContent() throws Exception;
    String categoryContent(String tid, String page, boolean filter, Map<String, String> extend) throws Exception;
    String detailContent(List<String> ids) throws Exception;
    String searchContent(String key, boolean quick, String page) throws Exception;
    String playerContent(String flag, String id, List<String> vipFlags) throws Exception;
    /** Optional TVBox type-2/3 parser hook; only Java/JAR runtimes can execute it. */
    default String parseExtended(int type, String parserKey, String parserName, String flag,
                                 String webUrl,
                                 List<VodSpiderSiteConfig.ParserEndpoint> parsers) throws Exception {
        throw new UnsupportedOperationException("当前Spider运行时不支持JAR扩展解析器");
    }
    default boolean manualVideoCheck() throws Exception { return false; }
    default boolean isVideoFormat(String url) throws Exception { return false; }
    @Override void close();
}
