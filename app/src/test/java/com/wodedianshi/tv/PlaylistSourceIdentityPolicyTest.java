package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlaylistSourceIdentityPolicyTest {
    @Test public void onlyNonemptyNonambiguousIdsAreUsable() {
        assertTrue(PlaylistSourceIdentityPolicy.isUsable("builtin.cn.cctv"));
        assertFalse(PlaylistSourceIdentityPolicy.isUsable(""));
        assertFalse(PlaylistSourceIdentityPolicy.isUsable("  "));
        assertFalse(PlaylistSourceIdentityPolicy.isUsable(null));
        assertFalse(PlaylistSourceIdentityPolicy.isUsable(
                PlaylistSourceIdentityPolicy.AMBIGUOUS_ID));
    }
}
