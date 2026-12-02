package com.wodedianshi.tv;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ChannelScopeProvenancePolicyTest {
    @Test public void sharedChannelAndRouteScopeSurvivesRouteRetirement() {
        Map<String, Set<String>> routes = new HashMap<>();
        routes.put("retired", new HashSet<>(Collections.singletonList("china")));

        Set<String> result = ChannelScopeProvenancePolicy.aggregate(
                new HashSet<>(Collections.singletonList("china")), routes,
                Collections.<String>emptySet());

        assertTrue(result.contains("china"));
    }

    @Test public void routeOnlyScopeDisappearsAfterItsLastOwnerIsRetired() {
        Map<String, Set<String>> routes = new HashMap<>();
        routes.put("retired", new HashSet<>(Collections.singletonList("geo:cities:cn-fuzhou")));

        Set<String> result = ChannelScopeProvenancePolicy.aggregate(
                Collections.<String>emptySet(), routes, Collections.<String>emptySet());

        assertFalse(result.contains("geo:cities:cn-fuzhou"));
    }

    @Test public void sharedRouteScopeSurvivesWhileAnotherRouteStillOwnsIt() {
        Map<String, Set<String>> routes = new HashMap<>();
        routes.put("retired", new HashSet<>(Arrays.asList("global", "geo:cities:cn-fuzhou")));
        routes.put("retained", new HashSet<>(Arrays.asList("global", "geo:cities:cn-xiamen")));

        Set<String> result = ChannelScopeProvenancePolicy.aggregate(
                Collections.<String>emptySet(), routes,
                new HashSet<>(Collections.singletonList("retained")));

        assertTrue(result.contains("global"));
        assertTrue(result.contains("geo:cities:cn-xiamen"));
        assertFalse(result.contains("geo:cities:cn-fuzhou"));
    }
}
