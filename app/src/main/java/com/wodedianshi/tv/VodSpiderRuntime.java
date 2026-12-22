package com.wodedianshi.tv;

import java.util.Map;
import java.util.List;
import java.util.function.Consumer;
import org.json.JSONObject;

/** Shared CatVod entrypoints implemented by the Java/JAR and QuickJS Spider engines. */
public interface VodSpiderRuntime extends AutoCloseable {
    String homeContent(boolean filter) throws Exception;
    String homeVideoContent() throws Exception;
    String categoryContent(String tid, String page, boolean filter, Map<String, String> extend) throws Exception;
    String detailContent(List<String> ids) throws Exception;
    String searchContent(String key, boolean quick, String page) throws Exception;
    String playerContent(String flag, String id, List<String> vipFlags) throws Exception;
    /** CatVod live-danmaku subscription; null means this Spider has no live source. */
    default AutoCloseable danmaku(String id, Consumer<JSONObject> emit) throws Exception { return null; }
    /** CatVod live-source playlist hook; VOD-only sources may keep the empty default. */
    default String liveContent(String url) throws Exception { return ""; }
    /** CatVod optional action hook used by interactive Spider sources. */
    default String action(String action) throws Exception { return "{}"; }
    /** CatVod parser hint: true means the host must manually verify the video URL. */
    default boolean manualVideoCheck() throws Exception { return false; }
    /** CatVod media sniffing hook for URLs that do not have reliable extensions. */
    default boolean isVideoFormat(String url) throws Exception { return false; }
    /** Optional TVBox type-2/3 parser hook; only Java/JAR runtimes can execute it. */
    default String parseExtended(int type, String parserKey, String parserName, String flag,
                                 String webUrl,
                                 List<VodSpiderSiteConfig.ParserEndpoint> parsers) throws Exception {
        throw new UnsupportedOperationException("当前Spider运行时不支持JAR扩展解析器");
    }
    @Override void close();
}
