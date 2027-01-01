package com.gathin.tvhome;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.Dns;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

/**
 * Local-network-only Home Assistant WebSocket client.
 * Connects only while Home is visible ({@link #start()} / {@link #stop()}), tracks only the
 * entities listed in {@link HaConfig#watchedEntities}, and backs off gently when HA is offline.
 */
final class HaClient {
    enum Status { DISCONNECTED, CONNECTING, CONNECTED, AUTH_ERROR }

    interface Listener {
        void onStatusChanged(Status status);
        void onStatesSnapshot(Map<String, HaState> states);
        void onStateUpdated(HaState state);
    }

    private static final long[] BACKOFF_MS = {5_000L, 15_000L, 30_000L};

    private final HaConfig config;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final OkHttpClient http;
    private final AtomicInteger nextId = new AtomicInteger(1);

    private WebSocket socket;
    private boolean started;
    private boolean authFailed;
    private int retryStep;
    private int getStatesId = -1;

    private final Runnable reconnectTask = this::connectNow;

    HaClient(HaConfig config, Listener listener) {
        this.config = config;
        this.listener = listener;
        // Socket-level LAN enforcement: refuse any resolved address outside private LAN / loopback.
        Dns lanOnlyDns = hostname -> {
            List<InetAddress> resolved = Dns.SYSTEM.lookup(hostname);
            List<InetAddress> allowed = new ArrayList<>();
            for (InetAddress addr : resolved) {
                if (HaConfig.isLanAddress(addr)) allowed.add(addr);
            }
            if (allowed.isEmpty()) {
                throw new UnknownHostException("Blocked non-LAN host: " + hostname);
            }
            return allowed;
        };
        this.http = new OkHttpClient.Builder()
                .dns(lanOnlyDns)
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .pingInterval(25, TimeUnit.SECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .build();
    }

    void start() {
        if (started) return;
        started = true;
        authFailed = false;
        retryStep = 0;
        connectNow();
    }

    void stop() {
        started = false;
        main.removeCallbacks(reconnectTask);
        WebSocket ws = socket;
        socket = null;
        if (ws != null) {
            try { ws.close(1000, "home hidden"); } catch (Exception ignored) {}
        }
        postStatus(Status.DISCONNECTED);
    }

    void shutdown() {
        stop();
        http.dispatcher().executorService().shutdown();
        http.connectionPool().evictAll();
    }

    void callService(String domain, String service, String entityId, JSONObject extraData) {
        WebSocket ws = socket;
        if (ws == null) return;
        try {
            JSONObject data = extraData != null ? new JSONObject(extraData.toString()) : new JSONObject();
            if (entityId != null && !entityId.isEmpty()) data.put("entity_id", entityId);
            JSONObject msg = new JSONObject();
            msg.put("id", nextId.getAndIncrement());
            msg.put("type", "call_service");
            msg.put("domain", domain);
            msg.put("service", service);
            msg.put("service_data", data);
            ws.send(msg.toString());
        } catch (Exception ignored) {
            // Best-effort: never crash the launcher on a service send failure.
        }
    }

    private void connectNow() {
        if (!started || authFailed) return;
        main.removeCallbacks(reconnectTask);
        WebSocket old = socket;
        socket = null;
        if (old != null) {
            try { old.cancel(); } catch (Exception ignored) {}
        }
        postStatus(Status.CONNECTING);
        Request req = new Request.Builder().url(config.wsUrl).build();
        socket = http.newWebSocket(req, new WebSocketListener() {
            @Override
            public void onMessage(@NonNull WebSocket ws, @NonNull String text) {
                if (ws != socket) return;
                handleMessage(ws, text);
            }

            @Override
            public void onFailure(@NonNull WebSocket ws, @NonNull Throwable t, Response response) {
                if (ws != socket) return;
                socket = null;
                postStatus(Status.DISCONNECTED);
                scheduleReconnect();
            }

            @Override
            public void onClosed(@NonNull WebSocket ws, int code, @NonNull String reason) {
                if (ws != socket) return;
                socket = null;
                postStatus(Status.DISCONNECTED);
                scheduleReconnect();
            }
        });
    }

    private void handleMessage(WebSocket ws, String text) {
        try {
            JSONObject msg = new JSONObject(text);
            String type = msg.optString("type", "");
            switch (type) {
                case "auth_required": {
                    JSONObject auth = new JSONObject();
                    auth.put("type", "auth");
                    auth.put("access_token", config.token);
                    ws.send(auth.toString());
                    break;
                }
                case "auth_ok": {
                    retryStep = 0;
                    postStatus(Status.CONNECTED);
                    getStatesId = nextId.getAndIncrement();
                    JSONObject getStates = new JSONObject();
                    getStates.put("id", getStatesId);
                    getStates.put("type", "get_states");
                    ws.send(getStates.toString());

                    JSONObject sub = new JSONObject();
                    sub.put("id", nextId.getAndIncrement());
                    sub.put("type", "subscribe_events");
                    sub.put("event_type", "state_changed");
                    ws.send(sub.toString());
                    break;
                }
                case "auth_invalid": {
                    authFailed = true;
                    socket = null;
                    try { ws.close(1000, "auth invalid"); } catch (Exception ignored) {}
                    postStatus(Status.AUTH_ERROR);
                    break;
                }
                case "result": {
                    if (msg.optInt("id", -1) == getStatesId && msg.optBoolean("success", false)) {
                        JSONArray arr = msg.optJSONArray("result");
                        Map<String, HaState> snapshot = new HashMap<>();
                        if (arr != null) {
                            for (int i = 0; i < arr.length(); i++) {
                                JSONObject item = arr.optJSONObject(i);
                                if (item == null) continue;
                                String entityId = item.optString("entity_id", "");
                                if (!config.watchedEntities.contains(entityId)) continue;
                                HaState s = HaState.fromJson(item);
                                if (s != null) snapshot.put(s.entityId, s);
                            }
                        }
                        main.post(() -> {
                            if (started) listener.onStatesSnapshot(snapshot);
                        });
                    }
                    break;
                }
                case "event": {
                    JSONObject ev = msg.optJSONObject("event");
                    if (ev == null) break;
                    JSONObject data = ev.optJSONObject("data");
                    if (data == null) break;
                    String entityId = data.optString("entity_id", "");
                    if (!config.watchedEntities.contains(entityId)) break;
                    HaState next = HaState.fromJson(data.optJSONObject("new_state"));
                    if (next != null) {
                        main.post(() -> {
                            if (started) listener.onStateUpdated(next);
                        });
                    }
                    break;
                }
                default:
                    break;
            }
        } catch (Exception ignored) {
            // Never let an unexpected payload disrupt Home.
        }
    }

    private void scheduleReconnect() {
        main.post(() -> {
            if (!started || authFailed) return;
            long delay = BACKOFF_MS[Math.min(retryStep, BACKOFF_MS.length - 1)];
            if (retryStep < BACKOFF_MS.length - 1) retryStep++;
            main.removeCallbacks(reconnectTask);
            main.postDelayed(reconnectTask, delay);
        });
    }

    private void postStatus(Status status) {
        main.post(() -> listener.onStatusChanged(status));
    }
}
