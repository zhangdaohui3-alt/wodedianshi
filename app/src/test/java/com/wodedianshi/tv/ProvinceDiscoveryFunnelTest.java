package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class ProvinceDiscoveryFunnelTest {
    @Test public void countsCandidatesAndAcceptedChannelsByProvinceWithoutGuessing() {
        ProvinceDiscoveryFunnel funnel = new ProvinceDiscoveryFunnel();
        funnel.candidate("福州新闻综合", "福建地方", "", "");
        funnel.candidate("厦门新闻综合", "福建地方", "", "");
        funnel.candidate("新闻综合", "News", "福建福州新闻综合", "");
        funnel.candidate("News", "International", "", "BBCNews");
        funnel.candidate("福州新闻", "浙江地方", "", "");

        funnel.preflightPassed("福州新闻综合", "福建地方", "", "");
        funnel.preflightPassed("厦门新闻综合", "福建地方", "", "");
        funnel.accepted("福州新闻综合", "福建地方", "", "", "local:fujian|fuzhou|news");
        funnel.accepted("福州新闻综合", "福建地方", "", "", "local:fujian|fuzhou|news");
        funnel.accepted("厦门新闻综合", "福建地方", "", "", "local:fujian|xiamen|news");
        funnel.catalogueRow("福州新闻综合", "福建地方", "", "");
        funnel.catalogueRow("厦门新闻综合", "福建地方", "", "");

        String summary = funnel.summary();
        assertTrue(summary.contains("[福建 candidates=3"));
        assertTrue(summary.contains("preflight_pass=2"));
        assertTrue(summary.contains("unique_accepted=2"));
        assertTrue(summary.contains("catalogue_rows=2"));
        assertTrue(summary.contains("unresolved_candidates=1"));
        assertTrue(summary.contains("conflicting_candidates=1"));
    }

    @Test public void epgOnlyProvinceMetadataIsCountedAndAmbiguousEvidenceIsNotAssigned() {
        ProvinceDiscoveryFunnel funnel = new ProvinceDiscoveryFunnel();
        // EPG-only Chinese metadata resolves the province without relying on
        // an ambiguous English city spelling such as "Fuzhou".
        funnel.candidate("Regional News", "News", "福建福州新闻综合", "");
        funnel.preflightPassed("Regional News", "Local", "福建福州新闻综合", "");
        funnel.reusedPreflight("Regional News", "Local", "福建福州新闻综合", "");
        funnel.catalogueRow("Regional News", "Local", "福建福州新闻综合", "");
        String summary = funnel.summary();
        assertTrue(summary.contains("[福建 candidates=1"));
        assertTrue(summary.contains("preflight_pass=1"));
        assertTrue(summary.contains("preflight_reused=1"));
        assertTrue(summary.contains("catalogue_rows=1"));
    }
}
