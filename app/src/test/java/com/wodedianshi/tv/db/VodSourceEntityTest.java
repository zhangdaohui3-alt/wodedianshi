package com.wodedianshi.tv.db;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Small deterministic checks for persisted provider health semantics. */
public class VodSourceEntityTest {
    @Test public void failureCountNeverStartsNegative() {
        VodSourceEntity source = new VodSourceEntity("cms", "CMS", "https://example.test/api",
                "", 0, true, true, true, true, 1L, 1L, 0L, 0L, -4, "");
        assertEquals(0, source.consecutiveFailures);
    }

    @Test public void sourceCapabilitiesAndUserEnabledChoiceAreIndependent() {
        VodSourceEntity source = new VodSourceEntity("cms", "CMS", "https://example.test/api",
                "token", 0, true, false, true, false, 1L, 2L, 0L, 0L, 0, "");
        assertTrue(source.searchable);
        assertFalse(source.quickSearch);
        assertTrue(source.filterable);
        assertFalse(source.enabled);
    }
}
