package com.wodedianshi.tv;

/** Resolution gates based on dimensions reported by the media catalogue. */
public final class VodResolutionPolicy {
    private VodResolutionPolicy() {}

    public static boolean is1080p(int width, int height) {
        return width >= 1920 && height >= 1080;
    }

    public static boolean is4k(int width, int height) {
        return width >= 3840 && height >= 2160;
    }
}
