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
 * Native CatVod dialog host with asynchronous callback patches, validation,
 * selectable fields and remote-friendly focus handling. Kept on platform UI
 * primitives to avoid adding a second UI toolkit to the TV app.
 */
public final class VodSpiderDialogBridge {
    private VodSpiderDialogBridge() {}

    private static final class Field {
        final String name;
        final boolean required;
        final int min;
        final int max;
        final EditText edit;
        final Spinner spinner;
        final TextView multi;
        final List<String> choices;
        final List<String> selected;
        boolean enabled;

        Field(String name, boolean required, int min, int max, EditText edit, Spinner spinner, TextView multi,
              List<String> choices, List<String> selected, boolean enabled) {
            this.name = name;
            this.required = required;
            this.min = min;
            this.max = max;
            this.edit = edit;
            this.spinner = spinner;
            this.multi = multi;
            this.choices = choices;
            this.selected = selected;
            this.enabled = enabled;
        }

        Object value() {
            if (multi != null) return new JSONArray(selected);
            if (spinner != null) {
                int index = spinner.getSelectedItemPosition();
                return index >= 0 && index < choices.size() ? choices.get(index) : "";
            }
            return edit.getText().toString();
        }

        boolean isEmpty() {
            if (multi != null) return selected.isEmpty();
            return String.valueOf(value()).trim().isEmpty();
        }

        boolean validate() {
            Object current = value();
            int length = multi != null ? selected.size()
                    : String.valueOf(current).codePointCount(0, String.valueOf(current).length());
            String error = null;
            if (required && isEmpty()) error = "必填";
            else if (length > 0 && length < min) error = multi != null ? "选择项太少" : "输入内容太短";
            else if (length > max) error = multi != null ? "选择项太多" : "输入内容太长";
            setError(error);
            return error == null;
        }

        void setError(String error) {
            if (edit != null) edit.setError(error);
            else if (multi != null) multi.setError(error);
        }

        void focus() {
            if (multi != null) multi.requestFocus();
            else if (edit != null) edit.requestFocus();
            else if (spinner != null) spinner.requestFocus();
        }
    }

    private static final class ButtonSpec {
        final String id;
        final String label;
        final boolean close;
        final boolean dismissOnly;
        final java.util.Set<String> validateFields;
        boolean enabled;
        ButtonSpec(String id, String label, boolean close, boolean enabled,
                   boolean dismissOnly, java.util.Set<String> validateFields) {
            this.id = id; this.label = label; this.close = close; this.enabled = enabled;
            this.dismissOnly = dismissOnly; this.validateFields = validateFields;
        }
    }

    public static CompletableFuture<String> show(
            String options, Function<String, CompletableFuture<String>> callback) {
        CompletableFuture<String> result = new CompletableFuture<>();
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
                TextView description = new TextView(activity);
                description.setText(message);
                description.setTextIsSelectable(config.optBoolean("copyable", false));
                description.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
                content.addView(description, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                ArrayList<Field> fields = readFields(activity, content, config.optJSONArray("inputs"));
                List<ButtonSpec> buttons = readButtons(config.optJSONArray("buttons"), fields, callback);
                AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                        .setTitle(config.optString("title", ""))
                        .setView(scroll)
                        .setCancelable(config.optBoolean("cancelable", true));
                if (buttons.isEmpty()) {
                    builder.setPositiveButton(android.R.string.ok, null)
                            .setNegativeButton(android.R.string.cancel, null);
                    buttons = new ArrayList<>();
                    java.util.Set<String> allFields = fieldNames(fields);
                    buttons.add(new ButtonSpec("ok", activity.getString(android.R.string.ok), true, true, false, allFields));
                    buttons.add(new ButtonSpec("cancel", activity.getString(android.R.string.cancel), true, true, true,
                            java.util.Collections.emptySet()));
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
                    final boolean[] busy = {false};
                    for (int i = 0; i < finalButtons.size(); i++) {
                        ButtonSpec spec = finalButtons.get(i);
                        dialog.getButton(which[i]).setEnabled(spec.enabled);
                        dialog.getButton(which[i]).setOnClickListener(view -> {
                            if (busy[0] || result.isDone() || !spec.enabled) return;
                            try {
                                if (spec.dismissOnly) {
                                    result.complete(null);
                                    dialog.dismiss();
                                    return;
                                }
                                JSONObject values = collectValues(fields, spec);
                                if (values == null) return;
                                JSONObject event = new JSONObject().put("button", spec.id).put("values", values);
                                if (callback == null) {
                                    result.complete(event.toString());
                                    dialog.dismiss();
                                    return;
                                }
                                busy[0] = true;
                                setControlsEnabled(dialog, fields, finalButtons, false);
                                CompletableFuture<String> action = callback.apply(event.toString());
                                if (action == null) throw new IllegalStateException("Spider Dialog callback returned null");
                                action.whenComplete((patch, error) -> activity.runOnUiThread(() -> {
                                    if (result.isDone()) return;
                                    busy[0] = false;
                                    if (error != null) {
                                        result.completeExceptionally(error);
                                        dialog.dismiss();
                                        return;
                                    }
                                    try {
                                        JSONObject update = patch == null || patch.trim().isEmpty()
                                                ? new JSONObject() : new JSONObject(patch);
                                        boolean invalid = applyPatch(update, fields, finalButtons, description);
                                        setControlsEnabled(dialog, fields, finalButtons, true);
                                        if (update.optBoolean("close", spec.close) && !invalid) {
                                            JSONObject finalValues = collectValues(fields, spec);
                                            if (finalValues != null) {
                                                result.complete(new JSONObject().put("button", spec.id)
                                                        .put("values", finalValues).toString());
                                                dialog.dismiss();
                                            }
                                        } else {
                                            for (Field field : fields) {
                                                if (field.enabled && field.edit != null) {
                                                    field.edit.requestFocus();
                                                    break;
                                                }
                                            }
                                        }
                                    } catch (Exception failure) {
                                        result.completeExceptionally(failure);
                                        dialog.dismiss();
                                    }
                                }));
                            } catch (Exception failure) {
                                busy[0] = false;
                                result.completeExceptionally(failure);
                                dialog.dismiss();
                            }
                        });
                    }
                    for (Field field : fields) {
                        if (field.enabled && field.edit != null && field.edit.isEnabled()) {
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
            boolean enabled = spec.optBoolean("enabled", true);
            if ("select".equals(type) || "multiselect".equals(type)) {
                JSONArray options = spec.optJSONArray("options");
                if (options == null || options.length() == 0)
                    throw new IllegalArgumentException("Dialog select/multiselect 缺少 options");
                ArrayList<String> labels = new ArrayList<>(), values = new ArrayList<>();
                for (int j = 0; j < options.length(); j++) {
                    JSONObject option = options.getJSONObject(j);
                    String value = option.optString("value", "");
                    String caption = option.optString("label", value);
                    if (value.trim().isEmpty() || caption.trim().isEmpty() || values.contains(value))
                        throw new IllegalArgumentException("Dialog options 的 value 必须唯一且非空");
                    values.add(value);
                    labels.add(caption);
                }
                if ("multiselect".equals(type)) {
                    int minItems = spec.optInt("minItems", 0);
                    int maxItems = spec.optInt("maxItems", Integer.MAX_VALUE);
                    if (minItems < 0 || maxItems < minItems || maxItems > 65536)
                        throw new IllegalArgumentException("Dialog minItems/maxItems 无效");
                    ArrayList<String> selected = new ArrayList<>();
                    JSONArray initial = spec.optJSONArray("value");
                    if (initial != null) {
                        for (int j = 0; j < initial.length(); j++) {
                            String value = initial.getString(j);
                            if (!values.contains(value) || selected.contains(value))
                                throw new IllegalArgumentException("Dialog multiselect 初始值无效");
                            selected.add(value);
                        }
                    } else if (spec.has("value")) {
                        throw new IllegalArgumentException("Dialog multiselect value 必须是字符串数组");
                    }
                    TextView picker = new TextView(activity);
                    picker.setFocusable(true);
                    picker.setClickable(true);
                    picker.setPadding(dp(activity, 12), dp(activity, 12), dp(activity, 12), dp(activity, 12));
                    picker.setBackgroundResource(android.R.drawable.edit_text);
                    Runnable updateLabel = () -> {
                        ArrayList<String> chosen = new ArrayList<>();
                        for (int k = 0; k < values.size(); k++)
                            if (selected.contains(values.get(k))) chosen.add(labels.get(k));
                        picker.setText(chosen.isEmpty() ? "请选择" : String.join("、", chosen));
                    };
                    updateLabel.run();
                    picker.setEnabled(enabled);
                    picker.setOnClickListener(view -> {
                        boolean[] checked = new boolean[values.size()];
                        for (int k = 0; k < values.size(); k++) checked[k] = selected.contains(values.get(k));
                        new AlertDialog.Builder(activity).setTitle(label)
                                .setMultiChoiceItems(labels.toArray(new String[0]), checked,
                                        (dialog, which, isChecked) -> checked[which] = isChecked)
                                .setNegativeButton("取消", null)
                                .setPositiveButton("确定", (dialog, which) -> {
                                    selected.clear();
                                    for (int k = 0; k < values.size(); k++)
                                        if (checked[k]) selected.add(values.get(k));
                                    updateLabel.run();
                                }).show();
                    });
                    parent.addView(picker, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 48)));
                    result.add(new Field(name, required, minItems, maxItems,
                            null, null, picker, values, selected, enabled));
                } else {
                    int minLength = spec.optInt("minLength", 0);
                    int maxLength = spec.optInt("maxLength", Integer.MAX_VALUE);
                    if (minLength < 0 || maxLength < minLength || maxLength > 65536)
                        throw new IllegalArgumentException("Dialog minLength/maxLength 无效");
                    int selected = 0;
                    String initial = spec.optString("value", "");
                    if (!initial.isEmpty()) {
                        selected = values.indexOf(initial);
                        if (selected < 0) throw new IllegalArgumentException("Dialog select 初始值不存在");
                    }
                    Spinner spinner = new Spinner(activity);
                    spinner.setAdapter(new ArrayAdapter<>(activity,
                            android.R.layout.simple_spinner_dropdown_item, labels));
                    spinner.setSelection(selected);
                    spinner.setEnabled(enabled);
                    parent.addView(spinner, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 48)));
                    result.add(new Field(name, required, minLength, maxLength,
                            null, spinner, null, values, new ArrayList<>(), enabled));
                }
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
                int minLength = spec.optInt("minLength", 0);
                int maxLength = spec.optInt("maxLength", Integer.MAX_VALUE);
                if (minLength < 0 || maxLength < minLength || maxLength > 65536)
                    throw new IllegalArgumentException("Dialog minLength/maxLength 无效");
                if (maxLength != Integer.MAX_VALUE)
                    edit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(maxLength)});
                edit.setEnabled(enabled);
                parent.addView(edit, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, "textarea".equals(type) ? 88 : 48)));
                result.add(new Field(name, required, minLength, maxLength, edit, null, null,
                        new ArrayList<>(), new ArrayList<>(), enabled));
            }
        }
        return result;
    }

    private static java.util.Set<String> fieldNames(List<Field> fields) {
        java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>();
        for (Field field : fields) names.add(field.name);
        return names;
    }

    private static List<ButtonSpec> readButtons(JSONArray buttons, List<Field> fields,
                                                 Function<String, CompletableFuture<String>> callback)
            throws Exception {
        ArrayList<ButtonSpec> result = new ArrayList<>();
        if (buttons == null) return result;
        if (buttons.length() < 1 || buttons.length() > 3)
            throw new IllegalArgumentException("Dialog buttons 数量必须为 1 至 3");
        java.util.HashSet<String> ids = new java.util.HashSet<>();
        java.util.Set<String> knownFields = fieldNames(fields);
        for (int i = 0; i < buttons.length(); i++) {
            JSONObject item = buttons.getJSONObject(i);
            String id = item.optString("id", "").trim();
            String label = item.optString("label", "").trim();
            if (id.isEmpty() || label.isEmpty() || !ids.add(id))
                throw new IllegalArgumentException("Dialog 按钮 id 和 label 必须唯一且非空");
            boolean close = item.optBoolean("close", true);
            if (!close && callback == null)
                throw new IllegalArgumentException("Nonclosing dialog buttons require callback");
            java.util.LinkedHashSet<String> validate = new java.util.LinkedHashSet<>();
            JSONArray names = item.optJSONArray("validate");
            if (names == null) validate.addAll(knownFields);
            else for (int j = 0; j < names.length(); j++) {
                String name = names.getString(j);
                if (!knownFields.contains(name))
                    throw new IllegalArgumentException("Unknown dialog input: " + name);
                validate.add(name);
            }
            result.add(new ButtonSpec(id, label, close, item.optBoolean("enabled", true),
                    false, validate));
        }
        return result;
    }

    private static JSONObject collectValues(List<Field> fields, ButtonSpec button) throws Exception {
        JSONObject values = new JSONObject();
        Field firstInvalid = null;
        for (Field field : fields) {
            field.setError(null);
            if (field.enabled && button.validateFields.contains(field.name)
                    && !field.validate() && firstInvalid == null) firstInvalid = field;
            values.put(field.name, field.value());
        }
        if (firstInvalid != null) {
            firstInvalid.focus();
            return null;
        }
        return values;
    }

    private static void setControlsEnabled(AlertDialog dialog, List<Field> fields,
                                           List<ButtonSpec> buttons, boolean busy) {
        int[] which = {DialogInterface.BUTTON_POSITIVE, DialogInterface.BUTTON_NEGATIVE,
                DialogInterface.BUTTON_NEUTRAL};
        for (int i = 0; i < buttons.size(); i++) {
            ButtonSpec button = buttons.get(i);
            dialog.getButton(which[i]).setEnabled(!busy && button.enabled);
        }
        for (Field field : fields) {
            if (field.edit != null) field.edit.setEnabled(!busy && field.enabled);
            if (field.spinner != null) field.spinner.setEnabled(!busy && field.enabled);
            if (field.multi != null) field.multi.setEnabled(!busy && field.enabled);
        }
    }

    private static boolean applyPatch(JSONObject patch, List<Field> fields,
                                      List<ButtonSpec> buttons, TextView message) throws Exception {
        if (patch.has("image") || patch.has("qrcode"))
            throw new UnsupportedOperationException("当前 Spider Dialog 暂不支持图片或二维码字段");
        if (patch.has("message")) {
            String text = patch.getString("message");
            message.setText(text);
            message.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (patch.has("values")) {
            JSONObject values = patch.getJSONObject("values");
            java.util.Iterator<String> names = values.keys();
            while (names.hasNext()) {
                String name = names.next();
                Field field = fields.stream().filter(item -> item.name.equals(name)).findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("未知 Spider Dialog 输入项：" + name));
                Object value = values.get(name);
                if (field.multi != null) {
                    if (!(value instanceof JSONArray)) throw new IllegalArgumentException("多选值必须是数组");
                    JSONArray selected = (JSONArray) value;
                    ArrayList<String> next = new ArrayList<>();
                    for (int i = 0; i < selected.length(); i++) {
                        String item = selected.getString(i);
                        if (!field.choices.contains(item) || next.contains(item))
                            throw new IllegalArgumentException("多选值不在候选项中或重复");
                        next.add(item);
                    }
                    field.selected.clear();
                    field.selected.addAll(next);
                    field.multi.setText(String.join("、", field.selected));
                    field.multi.setError(null);
                } else {
                    if (!(value instanceof String)) throw new IllegalArgumentException("输入值必须是字符串");
                    String text = (String) value;
                    if (field.spinner != null) {
                        int index = field.choices.indexOf(text);
                        if (!text.isEmpty() && index < 0) throw new IllegalArgumentException("下拉值不存在");
                        field.spinner.setSelection(Math.max(0, index));
                    } else {
                        field.edit.setText(text);
                        field.edit.setError(null);
                    }
                }
            }
        }
        if (patch.has("inputs")) {
            JSONArray updates = patch.getJSONArray("inputs");
            java.util.HashSet<String> seen = new java.util.HashSet<>();
            for (int i = 0; i < updates.length(); i++) {
                JSONObject item = updates.getJSONObject(i);
                String name = item.getString("name");
                if (!seen.add(name)) throw new IllegalArgumentException("Duplicate dialog input update");
                Field field = fields.stream().filter(value -> value.name.equals(name)).findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("未知 Spider Dialog 输入项：" + name));
                field.enabled = item.optBoolean("enabled", field.enabled);
            }
        }
        if (patch.has("buttons")) {
            JSONArray updates = patch.getJSONArray("buttons");
            java.util.HashSet<String> seen = new java.util.HashSet<>();
            for (int i = 0; i < updates.length(); i++) {
                JSONObject item = updates.getJSONObject(i);
                String id = item.getString("id");
                if (!seen.add(id)) throw new IllegalArgumentException("Duplicate dialog button update");
                ButtonSpec button = buttons.stream().filter(value -> value.id.equals(id)).findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("未知 Spider Dialog 按钮：" + id));
                button.enabled = item.optBoolean("enabled", button.enabled);
            }
        }
        boolean invalid = false;
        if (patch.has("errors")) {
            JSONObject errors = patch.getJSONObject("errors");
            java.util.Iterator<String> names = errors.keys();
            while (names.hasNext()) {
                String name = names.next();
                Field field = fields.stream().filter(item -> item.name.equals(name)).findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("未知 Spider Dialog 错误字段：" + name));
                String error = errors.isNull(name) ? null : errors.getString(name);
                field.setError(error);
                if (error != null && !error.isEmpty()) {
                    invalid = true;
                    if (field.enabled) field.focus();
                }
            }
        }
        return invalid;
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
