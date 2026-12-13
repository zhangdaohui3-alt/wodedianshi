package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class VodResolutionPolicyTest {
    @Test public void acceptsExactAndHigher1080pDimensions() {
        assertTrue(VodResolutionPolicy.is1080p(1920, 1080));
        assertTrue(VodResolutionPolicy.is1080p(2560, 1440));
        assertTrue(VodResolutionPolicy.is1080p(3840, 2160));
    }

    @Test public void rejectsDimensionsBelow1080p() {
        assertFalse(VodResolutionPolicy.is1080p(1919, 1080));
        assertFalse(VodResolutionPolicy.is1080p(1920, 1079));
        assertFalse(VodResolutionPolicy.is1080p(1280, 720));
    }

    @Test public void acceptsOnlyMetadataConfirmed4kDimensions() {
        assertTrue(VodResolutionPolicy.is4k(3840, 2160));
        assertTrue(VodResolutionPolicy.is4k(4096, 2160));
        assertFalse(VodResolutionPolicy.is4k(1920, 1080));
        assertFalse(VodResolutionPolicy.is4k(3840, 2159));
    }

    @Test public void rejectsFilenameOnlyOrUnknownDimensions() {
        assertFalse(VodResolutionPolicy.is4k(0, 0));
        assertFalse(VodResolutionPolicy.is4k(-1, -1));
    }
}
