package com.github.catvod;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.lang.ref.WeakReference;\nimport java.util.concurrent.CompletableFuture;\nimport java.util.function.Function;

/** Minimal host context and foreground-Activity bridge for CatVod Java Spider extensions. */
public final class Runtime {
    private static volatile Context applicationContext;
    private static volatile WeakReference<Activity> foregroundActivity = new WeakReference<>(null);

    private Runtime() {}

    public static void setContext(Context context) {
        applicationContext = context == null ? null : context.getApplicationContext();
    }

    /** Called by the host Activity when it enters the foreground. */
    public static void setActivity(Activity activity) {
        foregroundActivity = new WeakReference<>(activity);
    }

    /** Clears only the Activity that is leaving, never a newer foreground Activity. */
    public static void clearActivity(Activity activity) {
        WeakReference<Activity> reference = foregroundActivity;
        if (reference != null && reference.get() == activity)
            foregroundActivity = new WeakReference<>(null);
    }

    public static Activity activity() {
        Activity value = foregroundActivity == null ? null : foregroundActivity.get();
        return value == null || value.isFinishing() || value.isDestroyed() ? null : value;
    }

    public static Context context() {
        Context value = applicationContext;
        if (value == null) throw new IllegalStateException("Spider host context is not initialized");
        return value;
    }

    /** Host-owned interactive dialog bridge used by CatVod Java Spider extensions. */\n    public static CompletableFuture<String> dialog(String options, Function<String, CompletableFuture<String>> callback) {\n        return com.wodedianshi.tv.VodSpiderDialogBridge.show(options, callback);\n    }\n\n    public static void toast(String message) {
        Context value = applicationContext;
        if (value == null || message == null || message.isEmpty()) return;
        new Handler(Looper.getMainLooper()).post(
                () -> Toast.makeText(value, message, Toast.LENGTH_SHORT).show());
    }
}
