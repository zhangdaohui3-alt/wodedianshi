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
        if (kind == QUICKJS) return "需要 QuickJS Spider 运行时；当前构建尚未接通 CatVod JS 宿主接口";
        if (kind == PYTHON) return "需要 CPython Spider 运行时；当前构建尚未接通 CatVod Python 宿主接口";
        if (kind == JAVA_JAR) return "Java/JAR Spider 运行时不可用";
        return "Spider api 格式无效或不受支持";
    }
}
