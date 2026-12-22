package com.wodedianshi.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import com.github.catvod.Runtime;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * Small native host bridge for CatVod interactive Spider dialogs.
 * It intentionally supports the common text/select form path without pulling
 * another UI toolkit into the TV app. Unsupported callback/image/QR flows fail
 * explicitly rather than returning fabricated form results.
 */
public final class VodSpiderDialogBridge {
    private VodSpiderDialogBridge() {}

    private static final class Field {
        final String name;
        final boolean required;
        final EditText edit;
        final Spinner spinner;
        final List<String> choices;

        Field(String name, boolean required, EditText edit, Spinner spinner, List<String> choices) {
            this.name = name;
            this.required = required;
            this.edit = edit;
            this.spinner = spinner;
            this.choices = choices;
        }

        Object value() {
            if (spinner != null) {
                int index = spinner.getSelectedItemPosition();
                return index >= 0 && index < choices.size() ? choices.get(index) : "";
            }
            return edit.getText().toString();
        }
    }

    private static final class ButtonSpec {
        final String id;
        final String label;
        ButtonSpec(String id, String label) { this.id = id; this.label = label; }
    }

    public static CompletableFuture<String> show(
            String options, Function<String, CompletableFuture<String>> callback) {
        CompletableFuture<String> result = new CompletableFuture<>();
        if (callback != null) {
            result.completeExceptionally(new UnsupportedOperationException(
                    "MyTV Spider Dialog 暂不支持动态 callback；普通表单可直接使用"));
            return result;
        }
        final JSONObject config;
        try {
            config = new JSONObject(options == null ? "{}" : options);
            if (config.has("image") || config.has("qrcode"))
                throw new UnsupportedOperationException("当前 Spider Dialog 暂不支持图片或二维码字段");
        } catch (Exception invalid) {
            result.completeExceptionally(invalid);
            return result;
        }
        Activity activity = Runtime.activity();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            result.completeExceptionally(new IllegalStateException("当前没有可用的电视界面"));
            return result;
        }
        AtomicReference<AlertDialog> active = new AtomicReference<>();
        result.whenComplete((value, error) -> {
            if (result.isCancelled()) {
                AlertDialog dialog = active.get();
                if (dialog != null) activity.runOnUiThread(dialog::dismiss);
            }
        });
        activity.runOnUiThread(() -> {
            if (result.isDone() || activity.isFinishing() || activity.isDestroyed()) return;
            try {
                LinearLayout content = new LinearLayout(activity);
                content.setOrientation(LinearLayout.VERTICAL);
                int pad = dp(activity, 18);
                content.setPadding(pad, dp(activity, 8), pad, 0);
                ScrollView scroll = new ScrollView(activity);
                scroll.setFillViewport(false);
                scroll.addView(content);

                String message = config.optString("message", "");
                if (!message.isEmpty()) {
                    TextView description = new TextView(activity);
                    description.setText(message);
                    description.setTextIsSelectable(config.optBoolean("copyable", false));
                    content.addView(description, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                }

                ArrayList<Field> fields = readFields(activity, content, config.optJSONArray("inputs"));
                List<ButtonSpec> buttons = readButtons(config.optJSONArray("buttons"));
                AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                        .setTitle(config.optString("title", ""))
                        .setView(scroll)
                        .setCancelable(config.optBoolean("cancelable", true));
                if (buttons.isEmpty()) {
                    builder.setPositiveButton(android.R.string.ok, null)
                            .setNegativeButton(android.R.string.cancel, null);
                    buttons = new ArrayList<>();
                    buttons.add(new ButtonSpec("ok", activity.getString(android.R.string.ok)));
                    buttons.add(new ButtonSpec("cancel", activity.getString(android.R.string.cancel)));
                } else {
                    int[] which = {DialogInterface.BUTTON_POSITIVE, DialogInterface.BUTTON_NEGATIVE,
                            DialogInterface.BUTTON_NEUTRAL};
                    for (int i = 0; i < buttons.size(); i++) {
                        ButtonSpec button = buttons.get(i);
                        if (i == 0) builder.setPositiveButton(button.label, null);
                        else if (i == 1) builder.setNegativeButton(button.label, null);
                        else builder.setNeutralButton(button.label, null);
                    }
                }
                final List<ButtonSpec> finalButtons = buttons;
                AlertDialog dialog = builder.create();
                active.set(dialog);
                dialog.setOnCancelListener(ignored -> result.complete(null));
                dialog.setOnDismissListener(ignored -> {
                    if (!result.isDone()) result.complete(null);
                    active.compareAndSet(dialog, null);
                });
                dialog.setOnShowListener(ignored -> {
                    int[] which = {DialogInterface.BUTTON_POSITIVE, DialogInterface.BUTTON_NEGATIVE,
                            DialogInterface.BUTTON_NEUTRAL};
                    for (int i = 0; i < finalButtons.size(); i++) {
                        final int index = i;
                        dialog.getButton(which[i]).setOnClickListener(view -> {
                            try {
                                JSONObject values = new JSONObject();
                                for (Field field : fields) {
                                    Object value = field.value();
                                    String text = String.valueOf(value);
                                    if (field.required && text.trim().isEmpty()) {
                                        if (field.edit != null) field.edit.setError("必填");
                                        else field.spinner.requestFocus();
                                        return;
                                    }
                                    values.put(field.name, value);
                                }
                                JSONObject response = new JSONObject()
                                        .put("button", finalButtons.get(index).id)
                                        .put("values", values);
                                result.complete(response.toString());
                                dialog.dismiss();
                            } catch (Exception failure) {
                                result.completeExceptionally(failure);
                                dialog.dismiss();
                            }
                        });
                    }
                    for (Field field : fields) {
                        if (field.edit != null && field.edit.isEnabled()) {
                            field.edit.requestFocus();
                            break;
                        }
                    }
                });
                dialog.show();
                dialog.getWindow().setLayout(
                        Math.min(activity.getResources().getDisplayMetrics().widthPixels - dp(activity, 48),
                                dp(activity, 560)),
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                dialog.getWindow().getDecorView().requestFocus();
            } catch (Exception failure) {
                result.completeExceptionally(failure);
            }
        });
        return result;
    }

    private static ArrayList<Field> readFields(Activity activity, LinearLayout parent, JSONArray inputs)
            throws Exception {
        ArrayList<Field> result = new ArrayList<>();
        if (inputs == null) return result;
        java.util.HashSet<String> names = new java.util.HashSet<>();
        for (int i = 0; i < inputs.length(); i++) {
            JSONObject spec = inputs.getJSONObject(i);
            String name = spec.optString("name", "").trim();
            if (name.isEmpty() || !names.add(name))
                throw new IllegalArgumentException("Dialog 输入项名称必须非空且唯一");
            String type = spec.optString("type", "text");
            String label = spec.optString("label", name);
            TextView hint = new TextView(activity);
            hint.setText(label);
            hint.setPadding(0, dp(activity, 8), 0, dp(activity, 3));
            parent.addView(hint, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            String helperText = spec.optString("helperText", "");
            if (!helperText.isEmpty()) {
                TextView helper = new TextView(activity);
                helper.setText(helperText);
                helper.setTextSize(12);
                helper.setAlpha(0.78f);
                parent.addView(helper, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            boolean required = spec.optBoolean("required", false);
            if ("select".equals(type)) {
                JSONArray options = spec.optJSONArray("options");
                if (options == null || options.length() == 0)
                    throw new IllegalArgumentException("Dialog select 缺少 options");
                ArrayList<String> labels = new ArrayList<>(), values = new ArrayList<>();
                int selected = 0;
                String initial = spec.optString("value", "");
                for (int j = 0; j < options.length(); j++) {
                    JSONObject option = options.getJSONObject(j);
                    String value = option.optString("value", "");
                    String caption = option.optString("label", value);
                    if (value.isEmpty() || values.contains(value))
                        throw new IllegalArgumentException("Dialog select 的 value 必须唯一且非空");
                    values.add(value);
                    labels.add(caption);
                    if (value.equals(initial)) selected = j;
                }
                Spinner spinner = new Spinner(activity);
                spinner.setAdapter(new ArrayAdapter<>(activity,
                        android.R.layout.simple_spinner_dropdown_item, labels));
                spinner.setSelection(selected);
                spinner.setEnabled(spec.optBoolean("enabled", true));
                parent.addView(spinner, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 48)));
                result.add(new Field(name, required, null, spinner, values));
            } else {
                EditText edit = new EditText(activity);
                edit.setSingleLine(!"textarea".equals(type));
                if ("textarea".equals(type)) {
                    edit.setMinLines(3);
                    edit.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
                    edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
                } else if ("number".equals(type)) edit.setInputType(InputType.TYPE_CLASS_NUMBER);
                else if ("phone".equals(type)) edit.setInputType(InputType.TYPE_CLASS_PHONE);
                else if ("password".equals(type)) edit.setInputType(
                        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                else if (!"text".equals(type))
                    throw new IllegalArgumentException("不支持的 Dialog 输入类型：" + type);
                edit.setText(spec.optString("value", ""));
                if (spec.has("maxLength")) {
                    int maxLength = spec.optInt("maxLength", -1);
                    if (maxLength < 1 || maxLength > 65536)
                        throw new IllegalArgumentException("Dialog maxLength 必须为 1 至 65536");
                    edit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(maxLength)});
                }
                edit.setEnabled(spec.optBoolean("enabled", true));
                parent.addView(edit, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, "textarea".equals(type) ? 88 : 48)));
                result.add(new Field(name, required, edit, null, null));
            }
        }
        return result;
    }

    private static List<ButtonSpec> readButtons(JSONArray buttons) throws Exception {
        ArrayList<ButtonSpec> result = new ArrayList<>();
        if (buttons == null) return result;
        if (buttons.length() < 1 || buttons.length() > 3)
            throw new IllegalArgumentException("Dialog buttons 数量必须为 1 至 3");
        java.util.HashSet<String> ids = new java.util.HashSet<>();
        for (int i = 0; i < buttons.length(); i++) {
            JSONObject item = buttons.getJSONObject(i);
            String id = item.optString("id", "").trim();
            String label = item.optString("label", "").trim();
            if (id.isEmpty() || label.isEmpty() || !ids.add(id))
                throw new IllegalArgumentException("Dialog 按钮 id 和 label 必须唯一且非空");
            if (!item.optBoolean("close", true))
                throw new UnsupportedOperationException("当前 Spider Dialog 不支持非关闭型 callback 按钮");
            result.add(new ButtonSpec(id, label));
        }
        return result;
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
