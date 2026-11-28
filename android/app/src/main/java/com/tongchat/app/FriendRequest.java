package com.tongchat.app;

import org.json.JSONObject;

public class FriendRequest {
    public String id = "";
    public User user = new User();
    public String message = "";
    public long createdAt = 0;

    public static FriendRequest from(JSONObject o) {
        FriendRequest r = new FriendRequest();
        r.id = o.optString("id", "");
        JSONObject u = o.optJSONObject("user");
        if (u != null) r.user = User.from(u);
        r.message = o.optString("message", "");
        r.createdAt = o.optLong("createdAt", 0);
        return r;
    }
}
