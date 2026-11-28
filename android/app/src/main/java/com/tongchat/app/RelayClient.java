package com.tongchat.app;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

/** 中转连接：只走 WebSocket，收到即回调，不落任何存储 */
public class RelayClient {
    public interface Listener {
        void onOpen();
        void onClosed();
        void onFrame(JSONObject frame);
    }

    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final OkHttpClient client;
    private WebSocket socket;
    private boolean stopped = false;
    private boolean open = false;
    private int attempt = 0;
    private String wsUrl = "";
    private int generation = 0;

    public RelayClient(Listener listener) {
        this.listener = listener;
        this.client = new OkHttpClient.Builder()
                .pingInterval(20, TimeUnit.SECONDS)
                .connectTimeout(15, TimeUnit.SECONDS)
                .build();
    }

    public boolean isOpen() {
        return open;
    }

    public void connect(String baseUrl, String relayUrl, String token) {
        generation++;
        final int gen = generation;
        wsUrl = buildUrl(baseUrl, relayUrl, token);
        stopped = false;

        Request request = new Request.Builder().url(wsUrl).build();
        socket = client.newWebSocket(request, new WebSocketListener() {
            @Override
            public void onOpen(WebSocket webSocket, Response response) {
                if (gen != generation) return;
                open = true;
                attempt = 0;
                main.post(listener::onOpen);
            }

            @Override
            public void onMessage(WebSocket webSocket, String text) {
                if (gen != generation) return;
                JSONObject frame;
                try {
                    frame = new JSONObject(text);
                } catch (Exception e) {
                    return;
                }
                main.post(() -> listener.onFrame(frame));
            }

            @Override
            public void onClosed(WebSocket webSocket, int code, String reason) {
                if (gen != generation) return;
                open = false;
                main.post(listener::onClosed);
                scheduleReconnect();
            }

            @Override
            public void onFailure(WebSocket webSocket, Throwable t, Response response) {
                if (gen != generation) return;
                open = false;
                main.post(listener::onClosed);
                scheduleReconnect();
            }
        });
    }

    private void scheduleReconnect() {
        if (stopped) return;
        long delay = Math.min(15000, 800L * (1L << Math.min(attempt++, 5)));
        main.postDelayed(() -> {
            if (stopped) return;
            connectFromQueue();
        }, delay);
    }

    private void connectFromQueue() {
        // 复用上次的地址与 token
        String url = wsUrl;
        if (url.isEmpty()) return;
        Request request = new Request.Builder().url(url).build();
        generation++;
        final int gen = generation;
        socket = client.newWebSocket(request, new WebSocketListener() {
            @Override
            public void onOpen(WebSocket webSocket, Response response) {
                if (gen != generation) return;
                open = true;
                attempt = 0;
                main.post(listener::onOpen);
            }

            @Override
            public void onMessage(WebSocket webSocket, String text) {
                if (gen != generation) return;
                try {
                    JSONObject frame = new JSONObject(text);
                    main.post(() -> listener.onFrame(frame));
                } catch (Exception ignored) {
                }
            }

            @Override
            public void onClosed(WebSocket webSocket, int code, String reason) {
                if (gen != generation) return;
                open = false;
                main.post(listener::onClosed);
                scheduleReconnect();
            }

            @Override
            public void onFailure(WebSocket webSocket, Throwable t, Response response) {
                if (gen != generation) return;
                open = false;
                main.post(listener::onClosed);
                scheduleReconnect();
            }
        });
    }

    public boolean send(JSONObject frame) {
        WebSocket ws = socket;
        if (ws == null || !open) return false;
        return ws.send(frame.toString());
    }

    public void close() {
        stopped = true;
        generation++;
        open = false;
        WebSocket ws = socket;
        socket = null;
        if (ws != null) ws.close(1000, "client-close");
    }

    private static String buildUrl(String baseUrl, String relayUrl, String token) {
        String ws;
        if (relayUrl != null && !relayUrl.trim().isEmpty()) {
            ws = relayUrl.trim()
                    .replace("https://", "wss://")
                    .replace("http://", "ws://");
            while (ws.endsWith("/")) ws = ws.substring(0, ws.length() - 1);
            if (!ws.endsWith("/ws")) ws = ws + "/ws";
        } else {
            ws = baseUrl.replace("https://", "wss://").replace("http://", "ws://");
            while (ws.endsWith("/")) ws = ws.substring(0, ws.length() - 1);
            ws = ws + "/api/ws";
        }
        try {
            return ws + "?token=" + URLEncoder.encode(token, "UTF-8");
        } catch (Exception e) {
            return ws + "?token=" + token;
        }
    }
}
