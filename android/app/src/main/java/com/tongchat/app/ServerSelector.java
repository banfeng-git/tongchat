package com.tongchat.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * 内置多个服务器地址，启动时测速并自动选择可用且最快的一个。
 * 缓存 30 分钟；当前地址出现网络错误时立即强制重选。
 */
public final class ServerSelector {
    public interface Result { void done(String baseUrl); }

    private static final Object LOCK = new Object();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final List<Result> WAITERS = new ArrayList<>();
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .build();
    private static final long CACHE_MS = 30L * 60 * 1000;
    private static final long FAIL_COOLDOWN_MS = 60L * 1000;

    private static boolean running = false;
    private static long lastFailureAt = 0;

    private ServerSelector() {}

    /** force=true 时忽略 30 分钟缓存，立刻重新测速。 */
    public static void select(Context context, boolean force, Result result) {
        if (context == null) return;
        Context app = context.getApplicationContext();
        synchronized (LOCK) {
            if (result != null) WAITERS.add(result);
            if (running) return;
            running = true;
        }

        String current = Prefs.baseUrl(app);
        long checkedAt = Prefs.serverCheckedAt(app);
        if (!force && checkedAt > 0 && System.currentTimeMillis() - checkedAt < CACHE_MS) {
            finish(app, current, current);
            return;
        }
        race(app, current);
    }

    /** 网络失败时调用；60 秒内最多触发一次，避免每个请求都重测。 */
    public static void onNetworkFailure(Context context) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastFailureAt < FAIL_COOLDOWN_MS) return;
        lastFailureAt = now;
        select(context, true, null);
    }

    private static void race(Context app, String current) {
        List<String> urls = candidates(current);
        if (urls.isEmpty()) {
            finish(app, current, current);
            return;
        }

        AtomicBoolean done = new AtomicBoolean(false);
        AtomicReference<String> best = new AtomicReference<>();
        AtomicLong bestMs = new AtomicLong(Long.MAX_VALUE);
        AtomicInteger remaining = new AtomicInteger(urls.size());

        Runnable timeout = () -> {
            if (done.compareAndSet(false, true)) {
                String winner = best.get();
                finish(app, winner == null || winner.isEmpty() ? current : winner, current);
            }
        };
        MAIN.postDelayed(timeout, 7000);

        for (String url : urls) {
            long started = SystemClock.elapsedRealtime();
            Request request = new Request.Builder()
                    .url(url + "/api/config")
                    .header("Cache-Control", "no-cache")
                    .header("Accept", "application/json")
                    .get()
                    .build();
            CLIENT.newCall(request).enqueue(new Callback() {
                @Override
                public void onFailure(Call call, java.io.IOException e) {
                    oneDone();
                }

                @Override
                public void onResponse(Call call, Response response) {
                    try {
                        if (response.code() == 200 && response.body() != null) {
                            JSONObject data = new JSONObject(response.body().string());
                            if (data.has("siteName") && data.has("features")) {
                                long ms = SystemClock.elapsedRealtime() - started;
                                if (ms < bestMs.get()) {
                                    bestMs.set(ms);
                                    best.set(url);
                                }
                            }
                        }
                    } catch (Exception ignored) {
                    } finally {
                        response.close();
                        oneDone();
                    }
                }

                private void oneDone() {
                    if (remaining.decrementAndGet() == 0 && done.compareAndSet(false, true)) {
                        String winner = best.get();
                        finish(app, winner == null || winner.isEmpty() ? current : winner, current);
                    }
                }
            });
        }
    }

    private static List<String> candidates(String current) {
        Set<String> set = new LinkedHashSet<>();
        for (String raw : BuildConfig.SERVER_URLS.split(",")) {
            String value = clean(raw);
            if (!value.isEmpty()) set.add(value);
        }
        String existing = clean(current);
        if (!existing.isEmpty()) set.add(existing);
        return new ArrayList<>(set);
    }

    private static String clean(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) return "";
        if (!value.startsWith("http://") && !value.startsWith("https://")) value = "https://" + value;
        while (value.endsWith("/")) value = value.substring(0, value.length() - 1);
        return value;
    }

    private static void finish(Context app, String selected, String previous) {
        synchronized (LOCK) {
            running = false;
        }
        String chosen = clean(selected);
        if (chosen.isEmpty()) chosen = clean(previous);
        if (!chosen.isEmpty()) {
            Prefs.setBaseUrl(app, chosen);
            Prefs.setServerCheckedAt(app, System.currentTimeMillis());
        }

        List<Result> callbacks;
        synchronized (LOCK) {
            callbacks = new ArrayList<>(WAITERS);
            WAITERS.clear();
        }

        final String finalChosen = chosen;
        final boolean changed = !clean(previous).equalsIgnoreCase(finalChosen);
        MAIN.post(() -> {
            for (Result callback : callbacks) {
                try { callback.done(finalChosen); } catch (Exception ignored) {}
            }
            if (changed && !finalChosen.isEmpty()) {
                Session.get().onServerChanged();
            }
        });
    }
}
