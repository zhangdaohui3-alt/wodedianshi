package com.wodedianshi.tv;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Rebuilds aggregate channel membership from explicit independent owners.
 * A scope shared by a channel and one or more routes remains while any owner
 * remains; no set-difference inference is used.
 */
public final class ChannelScopeProvenancePolicy {
    private ChannelScopeProvenancePolicy() {}

    public static TreeSet<String> aggregate(Set<String> channelOwned,
            Map<String, ? extends Set<String>> routeOwned, Set<String> retainedUrls) {
        TreeSet<String> result = new TreeSet<>();
        addNonEmpty(result, channelOwned);
        if (routeOwned == null || retainedUrls == null) return result;
        for (String url : retainedUrls) {
            if (url == null) continue;
            Set<String> scopes = routeOwned.get(url);
            addNonEmpty(result, scopes);
        }
        return result;
    }

    private static void addNonEmpty(Set<String> target, Set<String> values) {
        if (values == null) return;
        for (String value : values) {
            if (ChannelCatalogueScopePolicy.isRetainableScope(value)) target.add(value);
        }
    }
}
