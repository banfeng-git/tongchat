package com.tongchat.app;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import android.text.TextUtils;

import org.json.JSONObject;

import androidx.core.content.ContextCompat;

/** 前台服务：让 WebSocket 在 App 退到后台后仍保持连接，从而能实时收消息。 */
public class RelayService extends Service {

    private static final int NOTIFICATION_ID = 9001;

    public static void start(Context context) {
        try {
            ContextCompat.startForegroundService(context, new Intent(context, RelayService.class));
        } catch (Exception ignored) {}
    }

    public static void stop(Context context) {
        try {
            context.stopService(new Intent(context, RelayService.class));
        } catch (Exception ignored) {}
    }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationHelper.ensureChannels(this);
        startForeground(NOTIFICATION_ID, NotificationHelper.serviceNotification(this));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Session s = Session.get();
        s.init(this);
        if (s.loggedIn()) {
            s.ensureConnected();
        } else {
            // 进程被系统回收后服务会重新拉起，此时内存中的登录态已丢失，用本地 token 静默恢复
            String saved = Prefs.token(this);
            if (!TextUtils.isEmpty(saved)) {
                s.token = saved;
                Api.me(this, new Api.Cb() {
                    @Override
                    public void ok(JSONObject data) {
                        JSONObject u = data.optJSONObject("user");
                        if (u != null) {
                            s.signIn(saved, User.from(u));
                            s.loadConfig();
                            s.loadFriends();
                            s.loadRequests();
                            s.ensureConnected();
                        }
                    }

                    @Override
                    public void fail(String message, int status) {
                        if (status == 401) {
                            Prefs.setToken(RelayService.this, "");
                            s.token = "";
                        }
                    }
                });
            }
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
