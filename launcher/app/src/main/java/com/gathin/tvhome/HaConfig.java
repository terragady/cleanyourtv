package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Home Assistant connection and panel configuration, loaded from app-private {@code ha-config.json}.
 * Pushed over ADB via {@link HaConfigProvider} so tokens stay out of git and config updates never need a rebuild.
 */
final class HaConfig {
    static final String FILE_NAME = "ha-config.json";
    static final String PREF_ENABLED = "ha_enabled";
    private static final int MAX_BYTES = 256 * 1024;

    static final class SensorItem {
        final String entityId;
        final String label;

        SensorItem(String entityId, String label) {
            this.entityId = entityId;
            this.label = label;
        }
    }

    static final class AlertItem {
        final String entityId;
        final String when;
        final String label;
        final boolean urgent;

        AlertItem(String entityId, String when, String label, boolean urgent) {
            this.entityId = entityId;
            this.when = when;
            this.label = label;
            this.urgent = urgent;
        }
    }

    static final class ControlItem {
        static final String TYPE_ACTION = "action";
        static final String TYPE_LIGHT = "light";
        static final String TYPE_CLIMATE = "climate";

        final String type;
        final String label;
        final String entityId;
        final double step;
        final List<String> modes;

        ControlItem(String type, String label, String entityId, double step, List<String> modes) {
            this.type = type;
            this.label = label;
            this.entityId = entityId;
            this.step = step;
            this.modes = modes;
        }
    }

    final String wsUrl;
    final String token;
    final List<SensorItem> sensors;
    final String wasteEntity;
    final List<AlertItem> alerts;
    final List<String> radios;
    final String radioLabel;
    final List<ControlItem> controls;
    final Set<String> watchedEntities;

    private HaConfig(String wsUrl, String token, List<SensorItem> sensors, String wasteEntity,
                     List<AlertItem> alerts, List<String> radios, String radioLabel,
                     List<ControlItem> controls) {
        this.wsUrl = wsUrl;
        this.token = token;
        this.sensors = Collections.unmodifiableList(sensors);
        this.wasteEntity = wasteEntity;
        this.alerts = Collections.unmodifiableList(alerts);
        this.radios = Collections.unmodifiableList(radios);
        this.radioLabel = radioLabel;
        this.controls = Collections.unmodifiableList(controls);
        Set<String> watched = new LinkedHashSet<>();
        for (SensorItem s : sensors) watched.add(s.entityId);
        if (!wasteEntity.isEmpty()) watched.add(wasteEntity);
        for (AlertItem a : alerts) watched.add(a.entityId);
        watched.addAll(radios);
        for (ControlItem c : controls) watched.add(c.entityId);
        this.watchedEntities = Collections.unmodifiableSet(watched);
    }

    static File file(Context ctx) {
        return new File(ctx.getFilesDir(), FILE_NAME);
    }

    static boolean isEnabled(Context ctx) {
        SharedPreferences prefs = ctx.getSharedPreferences(Config.SETTINGS_NAME, Context.MODE_PRIVATE);
        return prefs.getBoolean(PREF_ENABLED, true);
    }

    static void setEnabled(Context ctx, boolean enabled) {
        SharedPreferences prefs = ctx.getSharedPreferences(Config.SETTINGS_NAME, Context.MODE_PRIVATE);
        long rev = prefs.getLong(Config.SETTINGS_REVISION_KEY, 0) + 1;
        prefs.edit().putBoolean(PREF_ENABLED, enabled).putLong(Config.SETTINGS_REVISION_KEY, rev).apply();
    }

    static boolean hasConfigFile(Context ctx) {
        File f = file(ctx);
        return f.isFile() && f.length() > 0;
    }

    static HaConfig load(Context ctx) {
        File f = file(ctx);
        if (!f.isFile() || f.length() <= 0 || f.length() > MAX_BYTES) return null;
        try {
            return parse(readText(f));
        } catch (IOException e) {
            return null;
        }
    }

    /** Parses ha-config.json; returns null if URL, token, or LAN host validation fails. */
    static HaConfig parse(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        try {
            JSONObject obj = new JSONObject(raw);
            String wsUrl = toLanWebSocketUrl(obj.optString("url", ""));
            String token = obj.optString("token", "").trim();
            if (wsUrl == null || token.isEmpty()) return null;

            List<SensorItem> sensors = new ArrayList<>();
            JSONArray sensorArr = obj.optJSONArray("sensors");
            if (sensorArr != null) {
                for (int i = 0; i < sensorArr.length(); i++) {
                    JSONObject s = sensorArr.optJSONObject(i);
                    if (s == null) continue;
                    String entity = s.optString("entity", "").trim();
                    String label = s.optString("label", "").trim();
                    if (!entity.isEmpty()) {
                        sensors.add(new SensorItem(entity, label.isEmpty() ? entity : label));
                    }
                }
            }

            String wasteEntity = obj.optString("waste_entity", "").trim();

            List<AlertItem> alerts = new ArrayList<>();
            JSONArray alertArr = obj.optJSONArray("alerts");
            if (alertArr != null) {
                for (int i = 0; i < alertArr.length(); i++) {
                    JSONObject a = alertArr.optJSONObject(i);
                    if (a == null) continue;
                    String entity = a.optString("entity", "").trim();
                    String label = a.optString("label", "").trim();
                    if (entity.isEmpty() || label.isEmpty()) continue;
                    String when = a.optString("when", "").trim();
                    if (when.isEmpty()) {
                        when = entity.startsWith("lock.") ? "unlocked" : "on";
                    }
                    String sev = a.optString("severity", "").trim().toLowerCase(Locale.ROOT);
                    boolean urgent = "urgent".equals(sev) || (sev.isEmpty() && !entity.startsWith("lock."));
                    alerts.add(new AlertItem(entity, when, label, urgent));
                }
            }

            List<String> radios = new ArrayList<>();
            JSONArray radioArr = obj.optJSONArray("radios");
            if (radioArr != null) {
                for (int i = 0; i < radioArr.length(); i++) {
                    String entity = radioArr.optString(i, "").trim();
                    if (!entity.isEmpty()) radios.add(entity);
                }
            }
            String radioLabel = obj.optString("radio_label", "").trim();

            List<ControlItem> controls = new ArrayList<>();
            JSONArray ctrlArr = obj.optJSONArray("controls");
            if (ctrlArr != null) {
                for (int i = 0; i < ctrlArr.length(); i++) {
                    JSONObject c = ctrlArr.optJSONObject(i);
                    if (c == null) continue;
                    String type = c.optString("type", "").trim().toLowerCase(Locale.ROOT);
                    String entity = c.optString("entity", "").trim();
                    String label = c.optString("label", "").trim();
                    if (entity.isEmpty() || label.isEmpty()) continue;
                    if (!ControlItem.TYPE_ACTION.equals(type)
                            && !ControlItem.TYPE_LIGHT.equals(type)
                            && !ControlItem.TYPE_CLIMATE.equals(type)) continue;
                    double step = c.optDouble("step", 1.0);
                    if (Double.isNaN(step) || step <= 0 || step > 5.0) step = 1.0;
                    List<String> modes = new ArrayList<>();
                    JSONArray modesArr = c.optJSONArray("modes");
                    if (modesArr != null) {
                        for (int m = 0; m < modesArr.length(); m++) {
                            String mode = modesArr.optString(m, "").trim();
                            if (!mode.isEmpty()) modes.add(mode);
                        }
                    }
                    controls.add(new ControlItem(type, label, entity, step, Collections.unmodifiableList(modes)));
                }
            }

            if (sensors.isEmpty() && wasteEntity.isEmpty() && alerts.isEmpty() && radios.isEmpty() && controls.isEmpty()) return null;
            return new HaConfig(wsUrl, token, sensors, wasteEntity, alerts, radios, radioLabel, controls);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Converts http(s) or ws(s) URL into a Home Assistant WebSocket URL, rejecting any non-LAN host.
     */
    static String toLanWebSocketUrl(String url) {
        if (url == null) return null;
        String trimmed = url.trim();
        if (trimmed.isEmpty()) return null;
        try {
            URI uri = URI.create(trimmed);
            String scheme = uri.getScheme();
            if (scheme == null) return null;
            String wsScheme;
            switch (scheme.toLowerCase(Locale.ROOT)) {
                case "http":
                case "ws":
                    wsScheme = "ws";
                    break;
                case "https":
                case "wss":
                    wsScheme = "wss";
                    break;
                default:
                    return null;
            }
            String host = uri.getHost();
            if (!isLanHost(host)) return null;
            int port = uri.getPort();
            String authority = port > 0 ? host + ":" + port : host;
            return wsScheme + "://" + authority + "/api/websocket";
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Allows only RFC 1918 private IPv4 addresses, loopback, link-local, or mDNS .local hostnames. */
    static boolean isLanHost(String host) {
        if (host == null || host.isEmpty()) return false;
        String h = host.toLowerCase(Locale.ROOT);
        if ("localhost".equals(h) || h.endsWith(".local")) return true;
        String[] parts = h.split("\\.");
        if (parts.length != 4) return false;
        int[] octets = new int[4];
        for (int i = 0; i < 4; i++) {
            try {
                int v = Integer.parseInt(parts[i]);
                if (v < 0 || v > 255) return false;
                octets[i] = v;
            } catch (NumberFormatException e) {
                return false;
            }
        }
        int a = octets[0], b = octets[1];
        if (a == 10) return true;
        if (a == 192 && b == 168) return true;
        if (a == 172 && b >= 16 && b <= 31) return true;
        if (a == 127) return true;
        return a == 169 && b == 254;
    }

    static boolean isLanAddress(InetAddress addr) {
        return addr != null && (addr.isSiteLocalAddress() || addr.isLoopbackAddress() || addr.isLinkLocalAddress());
    }

    private static String readText(File file) throws IOException {
        try (FileInputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) > 0; ) {
                out.write(buf, 0, n);
                if (out.size() > MAX_BYTES) break;
            }
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }
}
