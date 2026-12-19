package com.wodedianshi.tv;

import java.util.Locale;

/** Classifies TVBox/CatVod type-3 Spider entrypoints before selecting an engine. */
public enum VodSpiderRuntimeKind {
    JAVA_JAR, QUICKJS, PYTHON, UNKNOWN;

    public static VodSpiderRuntimeKind fromApi(String api) {
        if (api == null) return UNKNOWN;
        String value = api.trim();
        if (value.isEmpty()) return UNKNOWN;
        int query = value.indexOf('?');
        int fragment = value.indexOf('#');
        int end = value.length();
        if (query >= 0) end = Math.min(end, query);
        if (fragment >= 0) end = Math.min(end, fragment);
        String path = value.substring(0, end).trim().toLowerCase(Locale.ROOT);
        if (path.endsWith(".js") || path.endsWith(".mjs")) return QUICKJS;
        if (path.endsWith(".py")) return PYTHON;
        return VodSpiderJavaRuntime.isValidClassName(value) ? JAVA_JAR : UNKNOWN;
    }

    public static String unsupportedMessage(VodSpiderRuntimeKind kind) {
        if (kind == QUICKJS) return "QuickJS Spider 必须通过会话管理器调用，不能作为 Java/JAR 直接加载";
        if (kind == PYTHON) return "Python Spider 需要可访问的 HTTP(S) .py 入口和有效的 CatVod Spider 类";
        if (kind == JAVA_JAR) return "Java/JAR Spider 运行时不可用";
        return "Spider api 格式无效或不受支持";
    }
}
