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
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/** Dedicated two-column replay guide; playback ownership stays in MainActivity. */
public final class ReplayProgrammeMenu {
    private static final int BG = 0xF20B1424;
    private static final int PANEL = 0xFF14243A;
    private static final int BLUE = 0xFF176CC0;
    private ReplayProgrammeMenu() {}

    public static void show(Activity activity, String channelName,
            List<ReplayProgrammeCatalog.Programme> source,
            Consumer<ReplayProgrammeCatalog.Programme> onSelect) {
        if (activity == null || source == null || source.isEmpty() || onSelect == null) return;
        final Dialog dialog = new Dialog(activity);
        final LinkedHashMap<String, ArrayList<ReplayProgrammeCatalog.Programme>> days = groupByDay(source);
        if (days.isEmpty()) return;

        LinearLayout shell = new LinearLayout(activity);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setPadding(dp(activity, 18), dp(activity, 14), dp(activity, 18), dp(activity, 14));
        shell.setBackground(panel(BG, dp(activity, 14), 0xFF456A96));

        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(activity, "回看节目单", 21, true);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(activity, 42), 1));
        TextView channel = text(activity, channelName, 16, true);
        channel.setTextColor(0xFFB9D9FF);
        channel.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        header.addView(channel, new LinearLayout.LayoutParams(-2, dp(activity, 42)));
        shell.addView(header);

        TextView hint = text(activity, "选择日期，再选择节目开始回看", 13, false);
        hint.setTextColor(0xFFB6C4D6);
        hint.setPadding(dp(activity, 4), 0, 0, dp(activity, 10));
        shell.addView(hint);

        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout dates = new LinearLayout(activity);
        dates.setOrientation(LinearLayout.VERTICAL);
        dates.setBackground(panel(0xFF101C2D, dp(activity, 9), 0xFF344B68));
        ScrollView dateScroll = new ScrollView(activity);
        dateScroll.addView(dates);
        body.addView(dateScroll, new LinearLayout.LayoutParams(dp(activity, 142), 0, 1));

        LinearLayout programmes = new LinearLayout(activity);
        programmes.setOrientation(LinearLayout.VERTICAL);
        ScrollView programmeScroll = new ScrollView(activity);
        programmeScroll.addView(programmes);
        LinearLayout.LayoutParams programmeParams = new LinearLayout.LayoutParams(0, 0, 1);
        programmeParams.leftMargin = dp(activity, 12);
        body.addView(programmeScroll, programmeParams);
        shell.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout footer = new LinearLayout(activity);
        footer.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        Button close = button(activity, "关闭", false);
        close.setOnClickListener(v -> dialog.dismiss());
        footer.addView(close, new LinearLayout.LayoutParams(dp(activity, 112), dp(activity, 42)));
        shell.addView(footer, new LinearLayout.LayoutParams(-1, dp(activity, 52)));

        final String[] selectedDay = {days.keySet().iterator().next()};
        final ArrayList<Button> dateButtons = new ArrayList<>();
        Runnable renderProgrammes = () -> {
            programmes.removeAllViews();
            List<ReplayProgrammeCatalog.Programme> rows = days.get(selectedDay[0]);
            if (rows == null || rows.isEmpty()) {
                TextView empty = text(activity, "当天暂无可回看节目", 16, false);
                empty.setGravity(Gravity.CENTER);
                programmes.addView(empty, new LinearLayout.LayoutParams(-1, dp(activity, 100)));
                return;
            }
            for (ReplayProgrammeCatalog.Programme item : rows) {
                LinearLayout row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(activity, 12), dp(activity, 8), dp(activity, 12), dp(activity, 8));
                row.setBackground(panel(PANEL, dp(activity, 8), 0xFF2C405B));
                row.setFocusable(true);
                row.setClickable(true);
                LinearLayout details = new LinearLayout(activity);
                details.setOrientation(LinearLayout.VERTICAL);
                TextView time = text(activity, formatTime(item.startMillis) + " – " + formatTime(item.endMillis), 13, true);
                time.setTextColor(0xFF91BCEB);
                TextView name = text(activity, item.title, 16, true);
                name.setMaxLines(2);
                details.addView(time);
                details.addView(name);
                row.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
                TextView routeCount = text(activity, item.routes.size() + " 路", 12, false);
                routeCount.setTextColor(0xFFB6C4D6);
                row.addView(routeCount, new LinearLayout.LayoutParams(dp(activity, 54), -2));
                row.setOnFocusChangeListener((v, focused) ->
                        row.setBackground(panel(focused ? BLUE : PANEL, dp(activity, 8),
                                focused ? 0xFF8FC6FF : 0xFF2C405B)));
                        row.setOnKeyListener((v, keyCode, event) -> {
                    if (event.getAction() == android.view.KeyEvent.ACTION_DOWN
                            && keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT) {
                        int dayIndex = new ArrayList<>(days.keySet()).indexOf(selectedDay[0]);
                        if (dayIndex >= 0 && dayIndex < dateButtons.size()) {
                            dateButtons.get(dayIndex).requestFocus();
                            return true;
                        }
                    }
                    return false;
                });
                row.setOnClickListener(v -> {
                    dialog.dismiss();
                    onSelect.accept(item);
                });
                LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, dp(activity, 66));
                rowParams.bottomMargin = dp(activity, 7);
                programmes.addView(row, rowParams);
            }
        };

        for (Map.Entry<String, ArrayList<ReplayProgrammeCatalog.Programme>> entry : days.entrySet()) {
            final String key = entry.getKey();
            Button date = button(activity, dateLabel(key), key.equals(selectedDay[0]));
            // Android TV focus must remain visually distinct from the selected day.
            date.setOnFocusChangeListener((v, focused) -> {
                if (focused) date.setBackground(panel(BLUE, dp(activity, 8), 0xFFFFFFFF));
                else styleDate(activity, date, key.equals(selectedDay[0]));
            });
            date.setOnKeyListener((v, keyCode, event) -> {
                if (event.getAction() == android.view.KeyEvent.ACTION_DOWN
                        && keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) {
                    if (programmes.getChildCount() > 0) {
                        programmes.getChildAt(0).requestFocus();
                        return true;
                    }
                }
                return false;
            });
            date.setOnClickListener(v -> {
                selectedDay[0] = key;
                for (Button b : dateButtons) styleDate(activity, b, b == date);
                programmeScroll.scrollTo(0, 0);
                renderProgrammes.run();
            });
            dateButtons.add(date);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(activity, 52));
            p.setMargins(dp(activity, 5), dp(activity, 5), dp(activity, 5), dp(activity, 2));
            dates.addView(date, p);
        }
        renderProgrammes.run();

        dialog.setContentView(shell);
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.dimAmount = 0.18f;
            window.setAttributes(lp);
            int width = Math.min(activity.getResources().getDisplayMetrics().widthPixels - dp(activity, 48), dp(activity, 1000));
            int height = Math.min(activity.getResources().getDisplayMetrics().heightPixels - dp(activity, 48), dp(activity, 620));
            window.setLayout(width, height);
        }
        if (dates.getChildCount() > 0) dates.getChildAt(0).requestFocus();
    }

    private static LinkedHashMap<String, ArrayList<ReplayProgrammeCatalog.Programme>> groupByDay(
            List<ReplayProgrammeCatalog.Programme> source) {
        ArrayList<ReplayProgrammeCatalog.Programme> sorted = new ArrayList<>();
        for (ReplayProgrammeCatalog.Programme programme : source)
            if (programme != null && programme.routes != null && !programme.routes.isEmpty())
                sorted.add(programme);
        Collections.sort(sorted, Comparator.comparingLong(p -> p.startMillis));
        LinkedHashMap<String, ArrayList<ReplayProgrammeCatalog.Programme>> result = new LinkedHashMap<>();
        SimpleDateFormat keyFormat = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
        for (ReplayProgrammeCatalog.Programme p : sorted) {
            String key = keyFormat.format(new Date(p.startMillis));
            ArrayList<ReplayProgrammeCatalog.Programme> day = result.get(key);
            if (day == null) { day = new ArrayList<>(); result.put(key, day); }
            day.add(p);
        }
        return result;
    }

    private static String dateLabel(String key) {
        try {
            Date date = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).parse(key);
            Calendar target = Calendar.getInstance(); target.setTime(date);
            Calendar today = Calendar.getInstance();
            Calendar yesterday = (Calendar) today.clone(); yesterday.add(Calendar.DAY_OF_YEAR, -1);
            if (sameDay(target, today)) return "今天";
            if (sameDay(target, yesterday)) return "昨天";
            return new SimpleDateFormat("MM月dd日", Locale.getDefault()).format(date);
        } catch (Exception ignored) { return key; }
    }

    private static boolean sameDay(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }
    private static String formatTime(long millis) {
        return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(millis));
    }
    private static Button button(Activity activity, String label, boolean selected) {
        Button b = new Button(activity);
        b.setText(label); b.setAllCaps(false); b.setTextColor(Color.WHITE); b.setTextSize(14);
        b.setGravity(Gravity.CENTER); b.setFocusable(true);
        b.setBackground(panel(selected ? BLUE : PANEL, dp(activity, 8), selected ? 0xFF8FC6FF : 0xFF344B68));
        return b;
    }
    private static void styleDate(Activity activity, Button b, boolean selected) {
        b.setBackground(panel(selected ? BLUE : PANEL, dp(activity, 8),
                selected ? 0xFF8FC6FF : 0xFF344B68));
    }
    private static TextView text(Activity activity, String value, int size, boolean bold) {
        TextView v = new TextView(activity); v.setText(value == null ? "" : value);
        v.setTextColor(Color.WHITE); v.setTextSize(size); v.setGravity(Gravity.CENTER_VERTICAL);
        if (bold) v.setTypeface(null, Typeface.BOLD);
        return v;
    }
    private static GradientDrawable panel(int color, int radiusPx, int stroke) {
        GradientDrawable d = new GradientDrawable(); d.setColor(color);
        d.setCornerRadius(radiusPx); d.setStroke(1, stroke); return d;
    }
    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
