package com.github.catvod.spider;

import android.content.Context;

/** Test-only stand-in for the optional CatVod JAR bootstrap class. */
public final class Init {
    public static Context receivedContext;
    public static boolean called;
    public static int callCount;
    public static boolean fail;

    private Init() {}

    public static void init(Context context) {
        if (fail) throw new IllegalStateException("fixture init failure");
        receivedContext = context;
        called = true;
        callCount++;
    }
}
