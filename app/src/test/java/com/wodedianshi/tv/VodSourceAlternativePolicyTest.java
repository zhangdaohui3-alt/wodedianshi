package com.wodedianshi.tv;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class VodSourceAlternativePolicyTest {
    @Test public void returnsOnlyUntriedCandidatesAfterSelectedSource() {
        List<String> candidates = Arrays.asList("A", "B", "C", "D");

        assertEquals(Arrays.asList("C", "D"), VodSourceAlternativePolicy.after(candidates, 1));
    }

    @Test public void skipsNullEntriesWithoutReorderingRemainingSources() {
        List<String> candidates = Arrays.asList("A", null, "C", null, "E");

        assertEquals(Arrays.asList("C", "E"), VodSourceAlternativePolicy.after(candidates, 1));
    }

    @Test public void invalidOrExhaustedIndexReturnsNoCandidates() {
        List<String> candidates = Arrays.asList("A", "B");

        assertTrue(VodSourceAlternativePolicy.after(null, 0).isEmpty());
        assertTrue(VodSourceAlternativePolicy.after(candidates, -1).isEmpty());
        assertTrue(VodSourceAlternativePolicy.after(candidates, 2).isEmpty());
        assertTrue(VodSourceAlternativePolicy.after(candidates, 1).isEmpty());
    }

    @Test public void emptyAndSingleSourcePoolsAreSafe() {
        assertEquals(Collections.emptyList(), VodSourceAlternativePolicy.after(
                Collections.<String>emptyList(), 0));
        assertEquals(Collections.emptyList(), VodSourceAlternativePolicy.after(
                Collections.singletonList("only"), 0));
    }

    @Test public void returnedCandidatesCannotMutateOriginalPool() {
        List<String> candidates = Arrays.asList("A", "B", "C");
        List<String> remaining = VodSourceAlternativePolicy.after(candidates, 0);

        try {
            remaining.add("D");
        } catch (UnsupportedOperationException expected) {
            assertEquals(Arrays.asList("A", "B", "C"), candidates);
            return;
        }
        throw new AssertionError("failover view must be immutable");
    }
}
