package com.fongmi.android.tv.ui.base;

import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Bundle;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.View;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.FragmentActivity;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.ui.dialog.RestoredSheets;
import com.fongmi.android.tv.utils.Util;

import org.greenrobot.eventbus.EventBus;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import me.jessyan.autosize.AutoSizeCompat;

public abstract class BaseActivity extends AppCompatActivity {

    private float convertedDensity;
    private float convertedScaledDensity;
    private int convertedDensityDpi;
    // Keep AutoSize's converted metrics inside this Activity. AutoSizeCompat also
    // rewrites Application Resources, which would otherwise resize the host app.
    private Resources isolatedResources;
    private Resources sourceResources;
    private float sourceDensity;
    private float sourceScaledDensity;
    private int sourceDensityDpi;

    protected abstract ViewBinding getBinding();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        RestoredState.prepare(this, savedInstanceState);
        super.onCreate(savedInstanceState);
        RestoredSheets.drop(this, savedInstanceState);
        if (!opens(savedInstanceState)) return;
        setContentView(getBinding().getRoot());
        EventBus.getDefault().register(this);
        initView(savedInstanceState);
        Util.hideSystemUI(this);
        setBackCallback();
        initEvent();
    }

    /** The window's view states, read with the app's class loader; one that cannot be read is dropped (RestoredState). */
    @Override
    protected void onRestoreInstanceState(@NonNull Bundle savedInstanceState) {
        RestoredState.restore(this, () -> super.onRestoreInstanceState(savedInstanceState));
    }

    /** Whether the page is set up at all. One that is not has finished itself, and Android goes straight to its onDestroy. */
    protected boolean opens(Bundle savedInstanceState) {
        return true;
    }

    protected FragmentActivity getActivity() {
        return this;
    }

    /** Screens with their own key handling report the press themselves first; the same press is logged once. */
    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        com.fongmi.android.tv.diagnostics.ExternalControl.key(this, event);
        return super.dispatchKeyEvent(event);
    }

    /** Mobile's wallpaper hook (the shared CrashActivity opts out); TV paints its backdrop with the theme's windowBackground. */
    protected boolean customWall() {
        return true;
    }

    protected void initView(Bundle savedInstanceState) {
    }

    protected void initEvent() {
    }

    protected boolean isVisible(View view) {
        return view.getVisibility() == View.VISIBLE;
    }

    protected boolean isGone(View view) {
        return view.getVisibility() == View.GONE;
    }

    protected void notifyItemChanged(RecyclerView view, RecyclerView.Adapter<?> adapter) {
        view.post(() -> adapter.notifyDataSetChanged());
    }

    private void setBackCallback() {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                onBackInvoked();
            }
        });
    }

    private Resources hackResources(Resources resources) {
        if (Looper.myLooper() != Looper.getMainLooper()) return resources;

        DisplayMetrics sourceMetrics = resources.getDisplayMetrics();
        if (isolatedResources == null || sourceResources != resources
                || sourceDensity != sourceMetrics.density
                || sourceScaledDensity != sourceMetrics.scaledDensity
                || sourceDensityDpi != sourceMetrics.densityDpi) {
            DisplayMetrics copy = new DisplayMetrics();
            copy.setTo(sourceMetrics);
            isolatedResources = new Resources(resources.getAssets(), copy,
                    new Configuration(resources.getConfiguration()));
            sourceResources = resources;
            sourceDensity = sourceMetrics.density;
            sourceScaledDensity = sourceMetrics.scaledDensity;
            sourceDensityDpi = sourceMetrics.densityDpi;
            convertedDensity = 0;
        }

        DisplayMetrics metrics = isolatedResources.getDisplayMetrics();
        if (convertedDensity != 0 && metrics.density == convertedDensity
                && metrics.scaledDensity == convertedScaledDensity
                && metrics.densityDpi == convertedDensityDpi) return isolatedResources;

        // AutoSizeCompat writes both the supplied Resources and Application Resources.
        // Run it on an Activity-owned Resources copy, then restore the Application metrics
        // and Configuration so the embedded TV app cannot shrink the host's UI.
        Resources appResources = App.get().getResources();
        DisplayMetrics appMetrics = new DisplayMetrics();
        appMetrics.setTo(appResources.getDisplayMetrics());
        Configuration appConfiguration = new Configuration(appResources.getConfiguration());
        try {
            AutoSizeCompat.autoConvertDensityOfGlobal(isolatedResources);
        } finally {
            appResources.getDisplayMetrics().setTo(appMetrics);
            appResources.getConfiguration().setTo(appConfiguration);
        }

        convertedDensity = metrics.density;
        convertedScaledDensity = metrics.scaledDensity;
        convertedDensityDpi = metrics.densityDpi;
        return isolatedResources;
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onSubscribe(Object o) {
    }

    @Override
    public Resources getResources() {
        return hackResources(super.getResources());
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        isolatedResources = null;
        sourceResources = null;
        convertedDensity = 0;
        Util.hideSystemUI(this);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) Util.hideSystemUI(this);
    }

    protected void onBackInvoked() {
        finish();
    }

    @Override
    protected void onDestroy() {
        EventBus.getDefault().unregister(this);
        super.onDestroy();
    }
}
