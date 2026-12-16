package com.github.catvod;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

/** Minimal host context bridge for CatVod Java Spider extensions. */
public final class Runtime {
    private static volatile Context applicationContext;

    private Runtime() {}

    public static void setContext(Context context) {
        applicationContext = context == null ? null : context.getApplicationContext();
    }

    public static Activity activity() { return null; }

    public static Context context() {
        Context value = applicationContext;
        if (value == null) throw new IllegalStateException("Spider host context is not initialized");
        return value;
    }

    public static void toast(String message) {
        Context value = applicationContext;
        if (value == null || message == null || message.isEmpty()) return;
        new Handler(Looper.getMainLooper()).post(
                () -> Toast.makeText(value, message, Toast.LENGTH_SHORT).show());
    }
}
