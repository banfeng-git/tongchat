package com.tongchat.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public final class Api {
    public interface Cb {
        void ok(JSONObject data);
        void fail(String message, int status);
    }

    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile OkHttpClient client;

    private Api() {}

    private static OkHttpClient client() {
        if (client == null) {
            synchronized (Api.class) {
                if (client == null) {
                    client = new OkHttpClient.Builder()
                            .connectTimeout(15, TimeUnit.SECONDS)
                            .readTimeout(30, TimeUnit.SECONDS)
                            .writeTimeout(30, TimeUnit.SECONDS)
                            .build();
                }
            }
        }
        return client;
    }

    public static String base(Context c) {
        return Prefs.baseUrl(c);
    }

    public static void call(Context c, String path, String method, JSONObject body, boolean auth, Cb cb) {
        Request.Builder builder = new Request.Builder().url(base(c) + path);
        if (auth) {
            String token = Prefs.token(c);
            if (!token.isEmpty()) builder.header("Authorization", "Bearer " + token);
        }

        RequestBody requestBody = body == null ? null : RequestBody.create(body.toString(), JSON);
        if ("GET".equals(method)) {
            builder.get();
        } else {
            builder.method(method, "DELETE".equals(method) ? (requestBody == null ? RequestBody.create("{}", JSON) : requestBody) : requestBody);
        }

        client().newCall(builder.build()).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                MAIN.post(() -> {
                    ServerSelector.onNetworkFailure(c);
                    cb.fail(e.getMessage() == null ? "网络连接失败" : e.getMessage(), 0);
                });
            }

            @Override
            public void onResponse(Call call, Response response) {
                String text = "";
                try {
                    text = response.body() != null ? response.body().string() : "";
                } catch (Exception ignored) {
                }
                JSONObject json = new JSONObject();
                if (!text.isEmpty()) {
                    try {
                        json = new JSONObject(text);
                    } catch (Exception e) {
                        json = new JSONObject();
                    }
                }
                final int status = response.code();
                final JSONObject data = json;
                final String raw = text;
                MAIN.post(() -> {
                    if (status >= 200 && status < 300) {
                        cb.ok(data);
                    } else {
                        if (status >= 500) ServerSelector.onNetworkFailure(c);
                        String msg = data.optString("error", "");
                        if (msg.isEmpty()) msg = "请求失败（" + status + "）";
                        if (status == 401) msg = "登录已失效，请重新登录";
                        cb.fail(msg, status);
                    }
                });
                response.close();
            }
        });
    }

    /* ------------------------------ 账号 ------------------------------ */

    public static void login(Context c, String username, String password, Cb cb) {
        JSONObject body = new JSONObject();
        try {
            body.put("username", username);
            body.put("password", password);
        } catch (Exception ignored) {}
        call(c, "/api/auth/login", "POST", body, false, cb);
    }

    public static void register(Context c, String username, String password, String displayName, Cb cb) {
        register(c, username, password, displayName, "🙂", cb);
    }

    public static void register(Context c, String username, String password, String displayName, String avatar, Cb cb) {
        JSONObject body = new JSONObject();
        try {
            body.put("username", username);
            body.put("password", password);
            body.put("displayName", displayName);
            body.put("avatar", avatar == null ? "🙂" : avatar);
        } catch (Exception ignored) {}
        call(c, "/api/auth/register", "POST", body, false, cb);
    }

    public static void updateProfile(Context c, String displayName, String avatar, Cb cb) {
        JSONObject body = new JSONObject();
        try {
            body.put("displayName", displayName);
            body.put("avatar", avatar == null ? "🙂" : avatar);
        } catch (Exception ignored) {}
        call(c, "/api/auth/profile", "POST", body, true, cb);
    }

    public static void me(Context c, Cb cb) {
        call(c, "/api/auth/me", "GET", null, true, cb);
    }

    public static void logout(Context c, Cb cb) {
        call(c, "/api/auth/logout", "POST", new JSONObject(), true, cb);
    }

    public static void config(Context c, Cb cb) {
        call(c, "/api/config", "GET", null, false, cb);
    }

    /* ------------------------------ 群聊 ------------------------------ */

    public static void groups(Context c, Cb cb) {
        call(c, "/api/groups", "GET", null, true, cb);
    }

    public static void createGroup(Context c, String name, org.json.JSONArray memberIds, Cb cb) {
        JSONObject body = new JSONObject();
        try {
            body.put("name", name);
            body.put("memberIds", memberIds);
        } catch (Exception ignored) {}
        call(c, "/api/groups", "POST", body, true, cb);
    }

    public static void groupInfo(Context c, String id, Cb cb) {
        call(c, "/api/groups/" + id, "GET", null, true, cb);
    }

    /* ------------------------------ 好友 ------------------------------ */

    public static void friends(Context c, Cb cb) {
        call(c, "/api/friends", "GET", null, true, cb);
    }

    public static void requests(Context c, Cb cb) {
        call(c, "/api/friends/requests", "GET", null, true, cb);
    }

    public static void search(Context c, String keyword, Cb cb) {
        call(c, "/api/friends/search?q=" + android.net.Uri.encode(keyword), "GET", null, true, cb);
    }

    public static void sendRequest(Context c, String username, Cb cb) {
        JSONObject body = new JSONObject();
        try {
            body.put("toUsername", username);
        } catch (Exception ignored) {}
        call(c, "/api/friends/requests", "POST", body, true, cb);
    }

    public static void respond(Context c, String id, String action, Cb cb) {
        JSONObject body = new JSONObject();
        try {
            body.put("id", id);
            body.put("action", action);
        } catch (Exception ignored) {}
        call(c, "/api/friends/respond", "POST", body, true, cb);
    }

    public static void setFriendRemark(Context c, String friendId, String remark, Cb cb) {
        JSONObject body = new JSONObject();
        try {
            body.put("friendId", friendId);
            body.put("remark", remark == null ? "" : remark);
        } catch (Exception ignored) {}
        call(c, "/api/friends/remark", "POST", body, true, cb);
    }

    public static void removeFriend(Context c, String friendId, Cb cb) {
        JSONObject body = new JSONObject();
        try {
            body.put("friendId", friendId);
        } catch (Exception ignored) {}
        call(c, "/api/friends/remove", "POST", body, true, cb);
    }

    /** 登录用户自助修改密码；成功后其他设备的会话会被服务端失效。 */
    public static void changePassword(Context c, String oldPassword, String newPassword, Cb cb) {
        JSONObject body = new JSONObject();
        try {
            body.put("oldPassword", oldPassword);
            body.put("newPassword", newPassword);
        } catch (Exception ignored) {}
        call(c, "/api/auth/password", "POST", body, true, cb);
    }
}
