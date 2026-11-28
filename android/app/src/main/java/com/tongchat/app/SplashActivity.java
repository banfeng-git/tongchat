package com.tongchat.app;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONArray;

/** 启动分流：已登录直接进消息页；未登录才展示品牌页并去登录。 */
public class SplashActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Session s = Session.get();
        s.init(this);
        String token = Prefs.token(this);

        if (!TextUtils.isEmpty(token)) {
            // 有本地资料时先把会话恢复好，Home 直接渲染；后台再校验 token
            User cached = Prefs.cachedUser(this);
            if (cached != null) {
                JSONArray friends = null;
                String raw = Prefs.friends(this, cached.id);
                if (raw != null && !raw.isEmpty()) {
                    try { friends = new JSONArray(raw); } catch (Exception ignored) {}
                }
                s.signIn(token, cached, friends);
            } else {
                s.restoreLocal(token);
            }
            startActivity(new Intent(this, HomeActivity.class));
            finish();
            return;
        }

        setContentView(R.layout.activity_splash);
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            startActivity(new Intent(this, AuthActivity.class));
            finish();
        }, 850);
    }
}
