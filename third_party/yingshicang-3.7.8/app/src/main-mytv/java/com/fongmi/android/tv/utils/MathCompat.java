package com.fongmi.android.tv.utils;

/**
 * Android 9 compatible equivalent of the Java 21 Math.clamp overloads used by
 * upstream YingShiCang 3.7.8. Kept as a host integration shim; upstream source
 * remains byte-for-byte preserved under the pinned third_party snapshot.
 */
public final class MathCompat {
    private MathCompat() {}

    public static int clamp(int value, int min, int max) {
        if (min > max) throw new IllegalArgumentException("min > max");
        return Math.max(min, Math.min(value, max));
    }

    public static long clamp(long value, long min, long max) {
        if (min > max) throw new IllegalArgumentException("min > max");
        return Math.max(min, Math.min(value, max));
    }

    /** Keeps upstream Math.clamp(long, int, int) expressions assignable to int. */
    public static int clamp(long value, int min, int max) {
        if (min > max) throw new IllegalArgumentException("min > max");
        return (int) Math.max((long) min, Math.min(value, (long) max));
    }

    public static float clamp(float value, float min, float max) {
        if (min > max) throw new IllegalArgumentException("min > max");
        return Math.max(min, Math.min(value, max));
    }

    public static double clamp(double value, double min, double max) {
        if (min > max) throw new IllegalArgumentException("min > max");
        return Math.max(min, Math.min(value, max));
    }
}
