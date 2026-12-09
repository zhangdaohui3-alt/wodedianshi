package com.wodedianshi.tv;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;
import java.util.function.Consumer;

/** China-first all-channel replay directory; playback remains owned by MainActivity. */
public final class ReplayChannelMenu {
    private static final int BG = 0xF20B1424;
    private static final int PANEL = 0xFF14243A;
    private static final int BLUE = 0xFF176CC0;

    private ReplayChannelMenu() {}

    public static void show(Activity activity,
            List<ReplayRuntimeResolver.ReplayChannel> channels,
            Consumer<ReplayRuntimeResolver.ReplayChannel> onSelect) {
        if (activity == null || channels == null || channels.isEmpty() || onSelect == null) return;
        final Dialog dialog = new Dialog(activity);
        LinearLayout shell = new LinearLayout(activity);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setPadding(dp(activity, 18), dp(activity, 14), dp(activity, 18), dp(activity, 14));
        shell.setBackground(panel(BG, dp(activity, 14), 0xFF456A96));

        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(activity, "中国频道回看", 21, true);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(activity, 42), 1));
        TextView count = text(activity, channels.size() + " 个可回看频道", 14, false);
        count.setTextColor(0xFFB9D9FF);
        header.addView(count, new LinearLayout.LayoutParams(-2, dp(activity, 42)));
        shell.addView(header);

        TextView hint = text(activity, "先选择频道，再选择日期和节目", 13, false);
        hint.setTextColor(0xFFB6C4D6);
        hint.setPadding(dp(activity, 4), 0, 0, dp(activity, 10));
        shell.addView(hint);

        ScrollView scroll = new ScrollView(activity);
        LinearLayout rows = new LinearLayout(activity);
        rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows);
        shell.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        for (ReplayRuntimeResolver.ReplayChannel item : channels) {
            if (item == null) continue;
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(activity, 14), dp(activity, 7), dp(activity, 14), dp(activity, 7));
            row.setBackground(panel(PANEL, dp(activity, 8), 0xFF2C405B));
            row.setFocusable(true);
            row.setClickable(true);
            TextView name = text(activity,
                    item.name == null || item.name.trim().isEmpty() ? item.tvgId : item.name,
                    17, true);
            TextView detail = text(activity, item.programmeCount + " 个可用节目", 12, false);
            detail.setTextColor(0xFFB6C4D6);
            row.addView(name);
            row.addView(detail);
            row.setOnFocusChangeListener((v, focused) ->
                    row.setBackground(panel(focused ? BLUE : PANEL, dp(activity, 8),
                            focused ? 0xFF8FC6FF : 0xFF2C405B)));
            row.setOnClickListener(v -> {
                dialog.dismiss();
                onSelect.accept(item);
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(activity, 64));
            p.bottomMargin = dp(activity, 7);
            rows.addView(row, p);
        }

        LinearLayout footer = new LinearLayout(activity);
        footer.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        Button close = new Button(activity);
        close.setText("关闭");
        close.setAllCaps(false);
        close.setTextColor(Color.WHITE);
        close.setBackground(panel(PANEL, dp(activity, 8), 0xFF456A96));
        close.setOnClickListener(v -> dialog.dismiss());
        footer.addView(close, new LinearLayout.LayoutParams(dp(activity, 112), dp(activity, 42)));
        shell.addView(footer, new LinearLayout.LayoutParams(-1, dp(activity, 52)));

        dialog.setContentView(shell);
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.dimAmount = 0.18f;
            window.setAttributes(lp);
            int width = Math.min(activity.getResources().getDisplayMetrics().widthPixels - dp(activity, 48),
                    dp(activity, 900));
            int height = Math.min(activity.getResources().getDisplayMetrics().heightPixels - dp(activity, 48),
                    dp(activity, 620));
            window.setLayout(width, height);
        }
        if (rows.getChildCount() > 0) rows.getChildAt(0).requestFocus();
        else close.requestFocus();
    }

    private static TextView text(Activity activity, String value, int size, boolean bold) {
        TextView view = new TextView(activity);
        view.setText(value == null ? "" : value);
        view.setTextColor(Color.WHITE);
        view.setTextSize(size);
        view.setGravity(Gravity.CENTER_VERTICAL);
        if (bold) view.setTypeface(null, Typeface.BOLD);
        return view;
    }

    private static GradientDrawable panel(int color, int radiusPx, int stroke) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radiusPx);
        drawable.setStroke(1, stroke);
        return drawable;
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
