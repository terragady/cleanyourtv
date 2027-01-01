package com.gathin.tvhome;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Home screen Home Assistant strip: quiet sensor + waste status line above a focusable pill row.
 * Stays completely hidden and offline when disabled in Launcher Settings or when no ha-config.json exists.
 */
final class HaPanel implements HaClient.Listener {
    private final Context ctx;
    private final View container;
    private final TextView sensorsView;
    private final TextView wasteView;
    private final LinearLayout alertsRow;
    private final LinearLayout pillsRow;
    private final Runnable onFocusUp;
    private final Runnable onFocusDown;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final float density;

    private final HaConfig config;
    private final HaClient client;
    private final HaControlDialog dialog;
    private final Map<String, HaState> states = new HashMap<>();
    private final List<TextView> controlViews = new ArrayList<>();
    private TextView radioButton;
    private View lastFocusedPill;
    private HaClient.Status status = HaClient.Status.DISCONNECTED;

    static HaPanel create(Context ctx, View container, Runnable onFocusUp, Runnable onFocusDown) {
        if (container == null) return null;
        if (!HaConfig.isEnabled(ctx)) {
            container.setVisibility(View.GONE);
            return null;
        }
        HaConfig cfg = HaConfig.load(ctx);
        if (cfg == null) {
            container.setVisibility(View.GONE);
            return null;
        }
        return new HaPanel(ctx, container, cfg, onFocusUp, onFocusDown);
    }

    private HaPanel(Context ctx, View container, HaConfig config, Runnable onFocusUp, Runnable onFocusDown) {
        this.ctx = ctx;
        this.container = container;
        this.config = config;
        this.onFocusUp = onFocusUp;
        this.onFocusDown = onFocusDown;
        this.density = ctx.getResources().getDisplayMetrics().density;

        this.sensorsView = container.findViewById(R.id.haSensors);
        this.wasteView = container.findViewById(R.id.haWaste);
        this.alertsRow = container.findViewById(R.id.haAlerts);
        this.pillsRow = container.findViewById(R.id.haPills);

        this.client = new HaClient(config, this);
        this.dialog = new HaControlDialog(ctx, client);

        buildPills();
        container.setVisibility(View.VISIBLE);
        renderAll();
    }

    void start() {
        client.start();
    }

    void stop() {
        dialog.dismiss();
        client.stop();
    }

    void dismissDialog() {
        dialog.dismiss();
    }

    void shutdown() {
        dialog.dismiss();
        client.shutdown();
    }

    boolean isVisible() {
        return container.getVisibility() == View.VISIBLE && !visiblePills().isEmpty();
    }

    boolean focusFromBelow() {
        return focusPill();
    }

    boolean focusFromAbove() {
        return focusPill();
    }

    private boolean focusPill() {
        List<View> visible = visiblePills();
        if (visible.isEmpty()) return false;
        View target = lastFocusedPill != null && visible.contains(lastFocusedPill) ? lastFocusedPill : visible.get(0);
        return target.requestFocus();
    }

    private void buildPills() {
        pillsRow.removeAllViews();
        controlViews.clear();

        View.OnKeyListener keyGuard = (v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                onFocusUp.run();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                onFocusDown.run();
                return true;
            }
            List<View> visible = visiblePills();
            int idx = visible.indexOf(v);
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (idx > 0) visible.get(idx - 1).requestFocus();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (idx >= 0 && idx + 1 < visible.size()) visible.get(idx + 1).requestFocus();
                return true;
            }
            return false;
        };

        for (int i = 0; i < config.controls.size(); i++) {
            final HaConfig.ControlItem item = config.controls.get(i);
            TextView pill = makePill(item.label, R.drawable.ha_pill_bg, i > 0);
            pill.setOnKeyListener(keyGuard);
            pill.setOnFocusChangeListener((v, hasFocus) -> {
                if (hasFocus) lastFocusedPill = v;
            });
            pill.setOnClickListener(v -> onControlClicked(item, pill));
            pillsRow.addView(pill);
            controlViews.add(pill);
        }

        if (!config.radios.isEmpty()) {
            String label = config.radioLabel.isEmpty() ? ctx.getString(R.string.ha_stop_radio) : config.radioLabel;
            radioButton = makePill(label, R.drawable.ha_radio_pill_bg, !controlViews.isEmpty());
            radioButton.setVisibility(View.GONE);
            radioButton.setOnKeyListener(keyGuard);
            radioButton.setOnFocusChangeListener((v, hasFocus) -> {
                if (hasFocus) lastFocusedPill = v;
            });
            radioButton.setOnClickListener(v -> stopPlayingRadios());
            pillsRow.addView(radioButton);
        }
    }

    private TextView makePill(String text, int bgRes, boolean marginStart) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(14);
        tv.setMaxLines(2);
        tv.setLineSpacing(dp(1), 1f);
        tv.setGravity(Gravity.CENTER);
        tv.setTextColor(ctx.getColorStateList(R.drawable.pill_text));
        tv.setBackgroundResource(bgRes);
        tv.setPadding(dp(18), dp(4), dp(18), dp(4));
        tv.setFocusable(true);
        tv.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(50));
        if (marginStart) lp.setMarginStart(dp(10));
        tv.setLayoutParams(lp);
        return tv;
    }

    private void onControlClicked(HaConfig.ControlItem item, TextView pill) {
        switch (item.type) {
            case HaConfig.ControlItem.TYPE_ACTION:
                fireAction(item.entityId);
                pill.setActivated(true);
                main.postDelayed(() -> pill.setActivated(false), 650);
                break;
            case HaConfig.ControlItem.TYPE_LIGHT:
                dialog.showLight(item, () -> states.get(item.entityId), pill::requestFocus);
                break;
            case HaConfig.ControlItem.TYPE_CLIMATE:
                dialog.showClimate(item, () -> states.get(item.entityId), pill::requestFocus);
                break;
            default:
                break;
        }
    }

    private void fireAction(String entityId) {
        int dot = entityId.indexOf('.');
        if (dot <= 0) return;
        String domain = entityId.substring(0, dot);
        String service;
        switch (domain) {
            case "button":
                service = "press";
                break;
            case "scene":
            case "script":
                service = "turn_on";
                break;
            default:
                service = "toggle";
                break;
        }
        client.callService(domain, service, entityId, null);
    }

    private void stopPlayingRadios() {
        for (String entityId : config.radios) {
            HaState s = states.get(entityId);
            if (s != null && s.isPlaying()) {
                client.callService("media_player", "turn_off", entityId, null);
            }
        }
    }

    private List<View> visiblePills() {
        List<View> out = new ArrayList<>();
        for (TextView tv : controlViews) {
            if (tv.getVisibility() == View.VISIBLE) out.add(tv);
        }
        if (radioButton != null && radioButton.getVisibility() == View.VISIBLE) {
            out.add(radioButton);
        }
        return out;
    }

    @Override
    public void onStatusChanged(HaClient.Status status) {
        this.status = status;
        renderStatusLine();
        pillsRow.setAlpha(status == HaClient.Status.CONNECTED ? 1f : 0.65f);
    }

    @Override
    public void onStatesSnapshot(Map<String, HaState> snapshot) {
        states.clear();
        states.putAll(snapshot);
        renderAll();
    }

    @Override
    public void onStateUpdated(HaState state) {
        states.put(state.entityId, state);
        renderAll();
        dialog.onStateUpdated(state);
    }

    private void renderAll() {
        renderStatusLine();
        renderControls();
        renderRadios();
    }

    private void renderStatusLine() {
        StringBuilder sb = new StringBuilder();
        for (HaConfig.SensorItem s : config.sensors) {
            HaState st = states.get(s.entityId);
            if (st == null || !st.available) continue;
            if (sb.length() > 0) sb.append("   ·   ");
            sb.append(s.label).append(' ').append(formatSensorValue(st));
        }
        if (sb.length() == 0) {
            if (status == HaClient.Status.AUTH_ERROR) {
                sensorsView.setText(R.string.ha_auth_error);
                sensorsView.setVisibility(View.VISIBLE);
            } else if (status == HaClient.Status.DISCONNECTED) {
                sensorsView.setText(R.string.ha_offline);
                sensorsView.setVisibility(View.VISIBLE);
            } else {
                sensorsView.setText("");
                sensorsView.setVisibility(View.GONE);
            }
        } else {
            sensorsView.setText(sb.toString());
            sensorsView.setVisibility(View.VISIBLE);
        }

        // Waste reminder badge: red when tomorrow (days_left == 1), orange when today (days_left == 0).
        HaState waste = config.wasteEntity.isEmpty() ? null : states.get(config.wasteEntity);
        if (waste != null && waste.available && (waste.daysLeft == 0 || waste.daysLeft == 1)) {
            String names = joinFractions(waste.fractions);
            String label = waste.daysLeft == 1
                    ? ctx.getString(R.string.ha_waste_tomorrow, names)
                    : ctx.getString(R.string.ha_waste_today, names);
            wasteView.setText(label);
            wasteView.setBackgroundResource(waste.daysLeft == 1
                    ? R.drawable.ha_waste_tomorrow_bg
                    : R.drawable.ha_waste_today_bg);
            wasteView.setVisibility(View.VISIBLE);
        } else {
            wasteView.setVisibility(View.GONE);
        }

        // Read-only conditional alert badges (e.g. front door open / unlocked).
        if (alertsRow != null) {
            alertsRow.removeAllViews();
            for (HaConfig.AlertItem alert : config.alerts) {
                HaState st = states.get(alert.entityId);
                if (st == null || !st.available || !alert.when.equalsIgnoreCase(st.state)) continue;
                TextView badge = new TextView(ctx);
                badge.setText(alert.label);
                badge.setTextColor(0xFFFFFFFF);
                badge.setTextSize(14);
                badge.setSingleLine(true);
                badge.setFocusable(false);
                badge.setPadding(dp(12), dp(4), dp(12), dp(4));
                badge.setBackgroundResource(alert.urgent
                        ? R.drawable.ha_waste_tomorrow_bg
                        : R.drawable.ha_waste_today_bg);
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                blp.setMarginStart(dp(12));
                alertsRow.addView(badge, blp);
            }
            alertsRow.setVisibility(alertsRow.getChildCount() > 0 ? View.VISIBLE : View.GONE);
        }
    }

    private void renderControls() {
        for (int i = 0; i < config.controls.size(); i++) {
            HaConfig.ControlItem item = config.controls.get(i);
            TextView pill = controlViews.get(i);
            HaState st = states.get(item.entityId);
            switch (item.type) {
                case HaConfig.ControlItem.TYPE_LIGHT: {
                    if (st != null && st.available) {
                        boolean on = "on".equals(st.state);
                        String sub = on ? st.brightnessPercent() + "%" : ctx.getString(R.string.off);
                        pill.setText(twoLine(item.label, sub));
                        pill.setActivated(on);
                    } else {
                        pill.setText(item.label);
                        pill.setActivated(false);
                    }
                    break;
                }
                case HaConfig.ControlItem.TYPE_CLIMATE: {
                    if (st != null && st.available) {
                        boolean off = "off".equals(st.state);
                        boolean activelyWorking = "heating".equals(st.hvacAction) || "cooling".equals(st.hvacAction);
                        String sub = formatClimateSub(st, off);
                        pill.setText(twoLine(item.label, sub));
                        // Highlight amber only when actively heating or cooling, so idle vs heating is clear at a glance.
                        pill.setActivated(activelyWorking);
                    } else {
                        pill.setText(item.label);
                        pill.setActivated(false);
                    }
                    break;
                }
                default:
                    pill.setText(item.label);
                    break;
            }
        }
    }

    private void renderRadios() {
        if (radioButton == null) return;
        boolean anyPlaying = false;
        for (String id : config.radios) {
            HaState s = states.get(id);
            if (s != null && s.isPlaying()) {
                anyPlaying = true;
                break;
            }
        }
        int want = anyPlaying ? View.VISIBLE : View.GONE;
        if (radioButton.getVisibility() != want) {
            boolean hadFocus = radioButton.isFocused();
            radioButton.setVisibility(want);
            if (hadFocus && want == View.GONE && !controlViews.isEmpty()) {
                controlViews.get(controlViews.size() - 1).requestFocus();
            }
        }
    }

    private String formatClimateSub(HaState st, boolean off) {
        StringBuilder sb = new StringBuilder();
        boolean hasCur = !Double.isNaN(st.currentTemp);
        boolean hasTgt = !off && !Double.isNaN(st.targetTemp);
        if (hasCur && hasTgt) {
            sb.append(HaControlDialog.formatTemp(st.currentTemp))
              .append("° → ")
              .append(HaControlDialog.formatTemp(st.targetTemp))
              .append('°');
        } else if (hasCur) {
            sb.append(HaControlDialog.formatTemp(st.currentTemp)).append('°');
        } else if (hasTgt) {
            sb.append(HaControlDialog.formatTemp(st.targetTemp)).append('°');
        }
        String actionLabel;
        if (off) {
            actionLabel = ctx.getString(R.string.off);
        } else if ("heating".equals(st.hvacAction)) {
            actionLabel = ctx.getString(R.string.ha_state_heating);
        } else if ("cooling".equals(st.hvacAction)) {
            actionLabel = ctx.getString(R.string.ha_state_cooling);
        } else if ("idle".equals(st.hvacAction) || "off".equals(st.hvacAction) || st.hvacAction.isEmpty()) {
            actionLabel = ctx.getString(R.string.ha_state_idle);
        } else {
            actionLabel = HaControlDialog.formatMode(st.hvacAction);
        }
        if (sb.length() > 0) sb.append(" · ");
        sb.append(actionLabel);
        return sb.toString();
    }

    private static CharSequence twoLine(String title, String subtitle) {
        SpannableString sp = new SpannableString(title + "\n" + subtitle);
        sp.setSpan(new RelativeSizeSpan(0.82f), title.length() + 1, sp.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sp;
    }

    private static String formatSensorValue(HaState st) {
        String val = st.state;
        try {
            double d = Double.parseDouble(val);
            val = String.format(Locale.US, "%.1f", d);
        } catch (NumberFormatException ignored) {}
        String unit = st.unit != null ? st.unit : "";
        if ("°C".equals(unit) || "°F".equals(unit)) return val + "°";
        return unit.isEmpty() ? val : val + " " + unit;
    }

    private static String joinFractions(List<String> list) {
        if (list == null || list.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(list.get(i));
        }
        return sb.toString();
    }

    private int dp(int v) {
        return Math.round(v * density);
    }
}
