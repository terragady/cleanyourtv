package com.gathin.tvhome;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Compact frosted-glass TV remote popups for Home Assistant dimmer and climate controls.
 * Left/Right adjusts brightness or target temperature with debounce; Back closes cleanly.
 */
final class HaControlDialog {
    private static final long DIMMER_DEBOUNCE_MS = 250L;
    private static final long CLIMATE_DEBOUNCE_MS = 350L;

    private final Context ctx;
    private final HaClient client;
    private final float density;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Dialog dialog;
    private Runnable pendingSend;
    private String activeEntityId;
    private Runnable refreshFromState;

    HaControlDialog(Context ctx, HaClient client) {
        this.ctx = ctx;
        this.client = client;
        this.density = ctx.getResources().getDisplayMetrics().density;
    }

    void dismiss() {
        cancelPending();
        activeEntityId = null;
        refreshFromState = null;
        if (dialog != null && dialog.isShowing()) {
            try { dialog.dismiss(); } catch (Exception ignored) {}
        }
        dialog = null;
    }

    void onStateUpdated(HaState state) {
        if (dialog != null && dialog.isShowing() && state != null
                && state.entityId.equals(activeEntityId) && pendingSend == null && refreshFromState != null) {
            refreshFromState.run();
        }
    }

    void showLight(HaConfig.ControlItem item, java.util.function.Supplier<HaState> stateSupplier, Runnable onDismiss) {
        dismiss();
        activeEntityId = item.entityId;
        HaState initial = stateSupplier.get();
        final int[] pct = {initial != null ? roundTo10(initial.brightnessPercent()) : 0};
        final boolean[] isOn = {initial != null && "on".equals(initial.state)};

        LinearLayout card = makeCard(380);

        LinearLayout header = makeRow();
        TextView title = makeText(item.label, 22, Color.WHITE);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView valueText = makeText("", 20, 0xCCFFFFFF);
        header.addView(valueText);
        card.addView(header);

        TextView toggleBtn = makePill("", false);
        LinearLayout.LayoutParams toggleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        toggleLp.topMargin = dp(18);
        card.addView(toggleBtn, toggleLp);

        // Brightness bar row: focusable container where Left/Right steps by 10%.
        LinearLayout barWrap = new LinearLayout(ctx);
        barWrap.setOrientation(LinearLayout.VERTICAL);
        barWrap.setFocusable(true);
        barWrap.setClickable(true);
        barWrap.setBackgroundResource(R.drawable.settings_choice_bg);
        barWrap.setPadding(dp(16), dp(12), dp(16), dp(14));
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        barLp.topMargin = dp(12);

        TextView barHint = makeText(ctx.getString(R.string.ha_dimmer_hint), 13, 0xB3FFFFFF);
        barWrap.addView(barHint);

        FrameLayout track = new FrameLayout(ctx);
        GradientDrawable trackBg = new GradientDrawable();
        trackBg.setColor(0x33FFFFFF);
        trackBg.setCornerRadius(dp(6));
        track.setBackground(trackBg);
        LinearLayout.LayoutParams trackLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(12));
        trackLp.topMargin = dp(10);

        View fill = new View(ctx);
        GradientDrawable fillBg = new GradientDrawable();
        fillBg.setColor(0xFFFFB74D);
        fillBg.setCornerRadius(dp(6));
        fill.setBackground(fillBg);
        track.addView(fill, new FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));
        barWrap.addView(track, trackLp);
        card.addView(barWrap, barLp);

        Runnable render = () -> {
            valueText.setText(isOn[0] ? pct[0] + "%" : ctx.getString(R.string.off));
            toggleBtn.setText(isOn[0] ? R.string.ha_turn_off : R.string.ha_turn_on);
            toggleBtn.setActivated(isOn[0]);
            track.post(() -> {
                int w = track.getWidth();
                if (w > 0) {
                    ViewGroup.LayoutParams flp = fill.getLayoutParams();
                    flp.width = isOn[0] ? Math.round(w * (pct[0] / 100f)) : 0;
                    fill.setLayoutParams(flp);
                }
            });
        };

        refreshFromState = () -> {
            HaState s = stateSupplier.get();
            if (s == null) return;
            isOn[0] = "on".equals(s.state);
            pct[0] = isOn[0] ? roundTo10(s.brightnessPercent()) : 0;
            render.run();
        };

        toggleBtn.setOnClickListener(v -> {
            cancelPending();
            if (isOn[0]) {
                isOn[0] = false;
                pct[0] = 0;
                client.callService("light", "turn_off", item.entityId, null);
            } else {
                isOn[0] = true;
                if (pct[0] <= 0) pct[0] = 60;
                JSONObject data = new JSONObject();
                try { data.put("brightness_pct", pct[0]); } catch (Exception ignored) {}
                client.callService("light", "turn_on", item.entityId, data);
            }
            render.run();
        });

        barWrap.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                int delta = keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ? 10 : -10;
                int next = Math.max(0, Math.min(100, (isOn[0] ? pct[0] : 0) + delta));
                pct[0] = next;
                isOn[0] = next > 0;
                render.run();
                scheduleSend(DIMMER_DEBOUNCE_MS, () -> {
                    if (pct[0] <= 0) {
                        client.callService("light", "turn_off", item.entityId, null);
                    } else {
                        JSONObject data = new JSONObject();
                        try { data.put("brightness_pct", pct[0]); } catch (Exception ignored) {}
                        client.callService("light", "turn_on", item.entityId, data);
                    }
                });
                return true;
            }
            return false;
        });

        render.run();
        showDialog(card, 400, barWrap, onDismiss);
    }

    void showClimate(HaConfig.ControlItem item, java.util.function.Supplier<HaState> stateSupplier, Runnable onDismiss) {
        dismiss();
        activeEntityId = item.entityId;
        HaState initial = stateSupplier.get();
        double minT = initial != null ? initial.minTemp : 16.0;
        double maxT = initial != null ? initial.maxTemp : 30.0;
        final double[] target = {initial != null && !Double.isNaN(initial.targetTemp) ? initial.targetTemp : 21.0};
        final String[] mode = {initial != null ? initial.state : "off"};

        List<String> modes = !item.modes.isEmpty() ? item.modes
                : (initial != null && !initial.hvacModes.isEmpty() ? initial.hvacModes
                : Arrays.asList("heat", "off"));

        LinearLayout card = makeCard(460);

        TextView title = makeText(item.label, 22, Color.WHITE);
        card.addView(title);

        TextView subtitle = makeText("", 14, 0xB3FFFFFF);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(4);
        card.addView(subtitle, subLp);

        // Target temperature stepper: focusable row, Left/Right adjusts by item.step.
        LinearLayout tempBox = new LinearLayout(ctx);
        tempBox.setOrientation(LinearLayout.HORIZONTAL);
        tempBox.setGravity(Gravity.CENTER);
        tempBox.setFocusable(true);
        tempBox.setClickable(true);
        tempBox.setBackgroundResource(R.drawable.settings_choice_bg);
        tempBox.setPadding(dp(18), dp(14), dp(18), dp(14));
        LinearLayout.LayoutParams tempLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tempLp.topMargin = dp(18);

        TextView leftArrow = makeText("◀", 18, 0x99FFFFFF);
        TextView targetText = makeText("", 30, Color.WHITE);
        targetText.setGravity(Gravity.CENTER);
        TextView rightArrow = makeText("▶", 18, 0x99FFFFFF);
        tempBox.addView(leftArrow);
        tempBox.addView(targetText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tempBox.addView(rightArrow);
        card.addView(tempBox, tempLp);

        TextView modeLabel = makeText(ctx.getString(R.string.ha_mode_label), 13, 0x99FFFFFF);
        LinearLayout.LayoutParams mlLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlLp.topMargin = dp(16);
        card.addView(modeLabel, mlLp);

        LinearLayout modeRow = makeRow();
        LinearLayout.LayoutParams mrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mrLp.topMargin = dp(8);
        List<TextView> modeButtons = new ArrayList<>();
        for (int i = 0; i < modes.size(); i++) {
            final String m = modes.get(i);
            TextView btn = makePill(formatMode(m), true);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, dp(42), 1f);
            if (i > 0) blp.setMarginStart(dp(8));
            modeRow.addView(btn, blp);
            modeButtons.add(btn);
            btn.setOnClickListener(v -> {
                mode[0] = m;
                JSONObject data = new JSONObject();
                try { data.put("hvac_mode", m); } catch (Exception ignored) {}
                client.callService("climate", "set_hvac_mode", item.entityId, data);
                updateModeButtons(modeButtons, modes, mode[0]);
            });
        }
        card.addView(modeRow, mrLp);

        Runnable render = () -> {
            HaState s = stateSupplier.get();
            StringBuilder sub = new StringBuilder();
            if (s != null && !Double.isNaN(s.currentTemp)) {
                sub.append(ctx.getString(R.string.ha_room_temp, formatTemp(s.currentTemp)));
            }
            if (s != null && !s.hvacAction.isEmpty()) {
                if (sub.length() > 0) sub.append("  ·  ");
                sub.append(formatMode(s.hvacAction));
            }
            subtitle.setText(sub.length() > 0 ? sub.toString() : formatMode(mode[0]));
            targetText.setText(formatTemp(target[0]) + "°");
            updateModeButtons(modeButtons, modes, mode[0]);
        };

        refreshFromState = () -> {
            HaState s = stateSupplier.get();
            if (s == null) return;
            if (!Double.isNaN(s.targetTemp)) target[0] = s.targetTemp;
            mode[0] = s.state;
            render.run();
        };

        tempBox.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                double delta = keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ? item.step : -item.step;
                double next = Math.round((target[0] + delta) * 10.0) / 10.0;
                next = Math.max(minT, Math.min(maxT, next));
                target[0] = next;
                render.run();
                final double sendVal = next;
                scheduleSend(CLIMATE_DEBOUNCE_MS, () -> {
                    JSONObject data = new JSONObject();
                    try { data.put("temperature", sendVal); } catch (Exception ignored) {}
                    client.callService("climate", "set_temperature", item.entityId, data);
                });
                return true;
            }
            return false;
        });

        render.run();
        showDialog(card, 480, tempBox, onDismiss);
    }

    private void showDialog(View content, int widthDp, View initialFocus, Runnable onDismiss) {
        Dialog d = new Dialog(ctx);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(content, new ViewGroup.LayoutParams(dp(widthDp), ViewGroup.LayoutParams.WRAP_CONTENT));
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setDimAmount(0.55f);
            w.setLayout(dp(widthDp), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        d.setOnDismissListener(dlg -> {
            cancelPending();
            activeEntityId = null;
            refreshFromState = null;
            if (onDismiss != null) onDismiss.run();
        });
        d.setOnKeyListener((dlg, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_ESCAPE && event.getAction() == KeyEvent.ACTION_UP) {
                dlg.dismiss();
                return true;
            }
            return false;
        });
        dialog = d;
        d.show();
        initialFocus.post(initialFocus::requestFocus);
    }

    private void scheduleSend(long delayMs, Runnable task) {
        cancelPending();
        pendingSend = () -> {
            pendingSend = null;
            task.run();
        };
        handler.postDelayed(pendingSend, delayMs);
    }

    private void cancelPending() {
        if (pendingSend != null) {
            handler.removeCallbacks(pendingSend);
            pendingSend = null;
        }
    }

    private LinearLayout makeCard(int widthDp) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.glass_panel);
        card.setPadding(dp(24), dp(22), dp(24), dp(22));
        card.setLayoutParams(new ViewGroup.LayoutParams(dp(widthDp), ViewGroup.LayoutParams.WRAP_CONTENT));
        return card;
    }

    private LinearLayout makeRow() {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private TextView makeText(String text, float sp, int color) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        tv.setSingleLine(true);
        return tv;
    }

    private TextView makePill(String text, boolean compact) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(compact ? 14 : 16);
        tv.setTextColor(ctx.getColorStateList(R.drawable.pill_text));
        tv.setBackgroundResource(R.drawable.ha_pill_bg);
        tv.setSingleLine(true);
        tv.setFocusable(true);
        tv.setClickable(true);
        return tv;
    }

    private void updateModeButtons(List<TextView> buttons, List<String> modes, String current) {
        for (int i = 0; i < buttons.size(); i++) {
            buttons.get(i).setActivated(modes.get(i).equals(current));
        }
    }

    private int dp(int v) {
        return Math.round(v * density);
    }

    static int roundTo10(int pct) {
        return Math.max(0, Math.min(100, ((pct + 5) / 10) * 10));
    }

    static String formatTemp(double v) {
        if (Math.abs(v - Math.rint(v)) < 0.05) {
            return String.format(Locale.US, "%.0f", v);
        }
        return String.format(Locale.US, "%.1f", v);
    }

    static String formatMode(String mode) {
        if (mode == null || mode.isEmpty()) return "";
        switch (mode) {
            case "fan_only": return "Fan";
            case "heat_cool": return "Auto";
            case "heating": return "Heating";
            case "cooling": return "Cooling";
            case "drying": return "Drying";
            case "idle": return "Idle";
            default:
                return Character.toUpperCase(mode.charAt(0)) + mode.substring(1);
        }
    }
}
