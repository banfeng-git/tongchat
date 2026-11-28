package com.tongchat.app;

import android.app.Application;

public class ChatApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        Session.get().init(this);
        NotificationHelper.ensureChannels(this);
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_BACKGROUND) Session.get().persistNow();
    }
}
