package com.wodedianshi.tv;

import java.util.Locale;

/** Region metadata is descriptive only: it must never remove otherwise valid VOD records. */
public final class VodRegionPolicy {
    private VodRegionPolicy() {}

    /** Overseas titles are valid catalogue entries; playback validation is a separate concern. */
    public static boolean isExplicitlyForeign(String area, String language) {
        return false;
    }

    /** M3U categories may be Chinese, overseas, generic, or absent; retain every VOD row. */
    public static boolean isChineseM3uCategory(String category) {
        return true;
    }
}
