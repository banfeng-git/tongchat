package com.tongchat.app;

import android.content.Context;
import android.content.SharedPreferences;

/** 本机偏好：服务器地址与登录 token（只存在设备本地） */
public final class Prefs {
    private static final String FILE = "tongchat";
    private static final String KEY_BASE = "base_url";
    private static final String KEY_TOKEN = "token";

    private Prefs() {}

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static String baseUrl(Context c) {
        String value = sp(c).getString(KEY_BASE, BuildConfig.DEFAULT_BASE_URL);
        return normalize(value);
    }

    public static void setBaseUrl(Context c, String value) {
        sp(c).edit().putString(KEY_BASE, normalize(value)).apply();
    }

    public static long serverCheckedAt(Context c) {
        return sp(c).getLong("server_checked_at", 0);
    }

    public static void setServerCheckedAt(Context c, long value) {
        sp(c).edit().putLong("server_checked_at", value).apply();
    }

    public static String token(Context c) {
        return sp(c).getString(KEY_TOKEN, "");
    }

    public static void setToken(Context c, String value) {
        sp(c).edit().putString(KEY_TOKEN, value == null ? "" : value).apply();
    }

    /** 好友列表本地缓存：启动时先显示，再后台刷新，避免每次都等接口。 */
    public static String friends(Context c, String uid) {
        if (uid == null || uid.isEmpty()) return "";
        return sp(c).getString("friends_" + uid, "");
    }

    public static void setFriends(Context c, String uid, String value) {
        if (uid == null || uid.isEmpty()) return;
        sp(c).edit().putString("friends_" + uid, value == null ? "" : value).apply();
    }

    /** 登录用户资料缓存：有 token 时下次启动直接进消息页，不再显示登录/恢复界面。 */
    public static User cachedUser(Context c) {
        String raw = sp(c).getString("me", "");
        if (raw == null || raw.isEmpty()) return null;
        try {
            return User.from(new org.json.JSONObject(raw));
        } catch (Exception e) {
            return null;
        }
    }

    public static void setUser(Context c, User user) {
        if (user == null) return;
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("id", user.id);
            o.put("publicId", user.publicId);
            o.put("username", user.username);
            o.put("displayName", user.displayName);
            o.put("avatar", user.avatar);
            o.put("role", user.role);
            o.put("status", user.status);
            sp(c).edit().putString("me", o.toString()).apply();
        } catch (Exception ignored) {}
    }

    public static void clearUser(Context c) {
        sp(c).edit().remove("me").apply();
    }

    public static String normalize(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) return BuildConfig.DEFAULT_BASE_URL;
        if (!value.startsWith("http://") && !value.startsWith("https://")) value = "https://" + value;
        while (value.endsWith("/")) value = value.substring(0, value.length() - 1);
        return value;
    }
}
