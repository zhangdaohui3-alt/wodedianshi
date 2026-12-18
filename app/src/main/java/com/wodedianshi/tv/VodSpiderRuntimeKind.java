package com.wodedianshi.tv;

/** Identifies the execution engine required by a CatVod site api declaration. */
public enum VodSpiderRuntimeKind {
    JAVA_JAR,
    QUICKJS,
    PYTHON,
    UNKNOWN;

    public static VodSpiderRuntimeKind fromApi(String api) {
        if (api == null) return UNKNOWN;
        String value = api.trim();
        if (value.isEmpty()) return UNKNOWN;
        String lower = value.toLowerCase(java.util.Locale.ROOT);
        int query = lower.indexOf('?');
        if (query >= 0) lower = lower.substring(0, query);
        int fragment = lower.indexOf('#');
        if (fragment >= 0) lower = lower.substring(0, fragment);
        if (lower.endsWith(".js") || lower.endsWith(".mjs")) return QUICKJS;
        if (lower.endsWith(".py")) return PYTHON;
        if (value.matches("[A-Za-z_$][A-Za-z0-9_$.]*")) return JAVA_JAR;
        return UNKNOWN;
    }
}
