package com.gathin.tvhome;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable snapshot of one Home Assistant entity's state and relevant attributes. */
final class HaState {
    final String entityId;
    final String state;
    final boolean available;
    final String unit;
    final int brightness;            // 0..255 for lights, -1 if absent
    final double currentTemp;        // NaN if absent
    final double targetTemp;         // NaN if absent
    final double minTemp;
    final double maxTemp;
    final String hvacAction;
    final List<String> hvacModes;
    final int daysLeft;              // for waste sensor, -1 if absent
    final List<String> fractions;    // for waste sensor

    private HaState(String entityId, String state, boolean available, String unit, int brightness,
                    double currentTemp, double targetTemp, double minTemp, double maxTemp,
                    String hvacAction, List<String> hvacModes, int daysLeft, List<String> fractions) {
        this.entityId = entityId;
        this.state = state;
        this.available = available;
        this.unit = unit;
        this.brightness = brightness;
        this.currentTemp = currentTemp;
        this.targetTemp = targetTemp;
        this.minTemp = minTemp;
        this.maxTemp = maxTemp;
        this.hvacAction = hvacAction;
        this.hvacModes = hvacModes;
        this.daysLeft = daysLeft;
        this.fractions = fractions;
    }

    static HaState fromJson(JSONObject obj) {
        if (obj == null) return null;
        String id = obj.optString("entity_id", "").trim();
        if (id.isEmpty()) return null;
        String state = obj.optString("state", "unknown");
        boolean available = !"unavailable".equals(state) && !"unknown".equals(state);
        JSONObject attrs = obj.optJSONObject("attributes");

        String unit = "";
        int brightness = -1;
        double currentTemp = Double.NaN;
        double targetTemp = Double.NaN;
        double minTemp = 5.0;
        double maxTemp = 35.0;
        String hvacAction = "";
        List<String> hvacModes = Collections.emptyList();
        int daysLeft = -1;
        List<String> fractions = Collections.emptyList();

        if (attrs != null) {
            unit = attrs.optString("unit_of_measurement", "");
            if (!attrs.isNull("brightness")) {
                brightness = attrs.optInt("brightness", -1);
            }
            if (!attrs.isNull("current_temperature")) {
                currentTemp = attrs.optDouble("current_temperature", Double.NaN);
            }
            if (!attrs.isNull("temperature")) {
                targetTemp = attrs.optDouble("temperature", Double.NaN);
            }
            if (!attrs.isNull("min_temp")) {
                double v = attrs.optDouble("min_temp", minTemp);
                if (!Double.isNaN(v)) minTemp = v;
            }
            if (!attrs.isNull("max_temp")) {
                double v = attrs.optDouble("max_temp", maxTemp);
                if (!Double.isNaN(v)) maxTemp = v;
            }
            hvacAction = attrs.optString("hvac_action", "");

            JSONArray modesArr = attrs.optJSONArray("hvac_modes");
            if (modesArr != null && modesArr.length() > 0) {
                List<String> list = new ArrayList<>(modesArr.length());
                for (int i = 0; i < modesArr.length(); i++) {
                    String m = modesArr.optString(i, "").trim();
                    if (!m.isEmpty()) list.add(m);
                }
                hvacModes = Collections.unmodifiableList(list);
            }

            if (!attrs.isNull("days_left")) {
                daysLeft = attrs.optInt("days_left", -1);
            }
            JSONArray fracArr = attrs.optJSONArray("fractions");
            if (fracArr != null && fracArr.length() > 0) {
                List<String> list = new ArrayList<>(fracArr.length());
                for (int i = 0; i < fracArr.length(); i++) {
                    JSONObject f = fracArr.optJSONObject(i);
                    if (f != null) {
                        String name = f.optString("name", "").trim();
                        if (!name.isEmpty()) list.add(name);
                    } else {
                        String name = fracArr.optString(i, "").trim();
                        if (!name.isEmpty()) list.add(name);
                    }
                }
                fractions = Collections.unmodifiableList(list);
            }
        }

        return new HaState(id, state, available, unit, brightness, currentTemp, targetTemp,
                minTemp, maxTemp, hvacAction, hvacModes, daysLeft, fractions);
    }

    int brightnessPercent() {
        if (!"on".equals(state)) return 0;
        if (brightness < 0) return 100;
        return Math.max(0, Math.min(100, (int) Math.round(brightness * 100.0 / 255.0)));
    }

    boolean isPlaying() {
        return "playing".equals(state);
    }
}
